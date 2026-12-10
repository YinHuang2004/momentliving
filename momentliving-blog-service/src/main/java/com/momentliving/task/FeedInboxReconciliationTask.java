package com.momentliving.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.momentliving.constant.RedisConstants;
import com.momentliving.entity.Blog;
import com.momentliving.entity.Follow;
import com.momentliving.mapper.BlogMapper;
import com.momentliving.mapper.FollowMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Feed 收件箱对账任务（投递缺失补投）：按 MySQL 真源扫描近 7 天笔记，
 * 逐个检查每个粉丝收件箱 {@code feed:{粉丝id}} 是否已含该笔记，缺失即补 ZADD。
 *
 * <p>定位与秒杀链路的 {@code SeckillReconciliationTask} 同构：MQ 重试 + DLX 兜住了
 * 「整条消息失败」，但「部分粉丝 ZADD 失败后消息被 ACK」（如极端情况下 Redis 抖动
 * 恰好落在循环中段且重试耗尽前的某一轮成功了）无法靠重放整条消息收敛——
 * 本任务按「笔记 × 粉丝」粒度对账，把缺失的那一格补上，收件箱最终一致。
 *
 * <p>幂等性：补投用的 ZADD 与正常投递完全同构（member=blogId、score=当前毫秒时间戳），
 * 已存在的笔记重复 ZADD 只会覆盖 score、不产生第二条记录，重复执行安全。
 *
 * <p>成本与扩展点：每轮 O(笔记数 × 粉丝数) 次 ZSCORE 点查——学习量级（百级笔记、
 * 百级粉丝）单轮秒级完成；量级上来后的演进：① ZSCORE 改 pipeline 批量；
 * ② 只扫「发布后 N 小时内」的笔记（投递缺失在头几分钟就暴露，7 天窗口是保守兜底）；
 * ③ 粉丝列表分页 + 多实例按 blogId 分片（当前用 Redis 锁防多实例重复扫）。
 */
@Slf4j
@Component
public class FeedInboxReconciliationTask {

    /** 对账窗口：近 7 天内发布的笔记（与 ClosedOrderCompensationTask 的 7 天口径一致） */
    private static final int SCAN_DAYS = 7;

    /** 任务互斥锁：多实例部署时只允许一个实例执行本轮对账 */
    private static final String LOCK_KEY = "lock:task:feed-inbox-reconcile";

    /**
     * 解锁 Lua：只有锁的 value 仍等于本次持有的 token 才删除。
     * 防误删——执行超过 55s 后锁已过期、可能已被其他实例重新获取，此时盲目 DEL
     * 会把别人的新锁删掉，导致两个实例并行对账；token 校验保证只释放自己的锁。
     * 与 ShopServiceImpl 的 UNLOCK_SCRIPT 同一写法（风格统一）。
     */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('del', KEYS[1]) else return 0 end", Long.class);

    @Resource
    private BlogMapper blogMapper;
    @Resource
    private FollowMapper followMapper;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /** 每 60s 扫描近 7 天笔记，对缺失的收件箱条目补投；抢不到锁则本轮跳过 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void reconcileFeedInboxes() {
        // 锁 value 用随机 token 而非固定 "1"：解锁时 Lua 校验 token，只释放自己持有的锁
        String lockToken = UUID.randomUUID().toString();
        Boolean locked = stringRedisTemplate.opsForValue()
                .setIfAbsent(LOCK_KEY, lockToken, Duration.ofSeconds(55));
        if (!Boolean.TRUE.equals(locked)) {
            return; // 其他实例正在执行本轮对账
        }
        try {
            long repaired = reconcile();
            if (repaired > 0) {
                log.warn("Feed 收件箱对账完成，补投 {} 条缺失条目", repaired);
            }
        } catch (Exception e) {
            log.error("Feed 收件箱对账异常，下一轮继续", e);
        } finally {
            // token 校验解锁：锁已过期并被其他实例接管时返回 0，不会误删别人的锁
            stringRedisTemplate.execute(UNLOCK_SCRIPT, List.of(LOCK_KEY), lockToken);
        }
    }

    private long reconcile() {
        List<Blog> blogs = blogMapper.selectList(new LambdaQueryWrapper<Blog>()
                .ge(Blog::getCreateTime, LocalDateTime.now().minusDays(SCAN_DAYS))
                .select(Blog::getId, Blog::getUserId));
        long repaired = 0;
        long now = System.currentTimeMillis();
        for (Blog blog : blogs) {
            Long blogId = blog.getId();
            List<Follow> follows = followMapper.selectList(new LambdaQueryWrapper<Follow>()
                    .eq(Follow::getFollowUserId, blog.getUserId())
                    .select(Follow::getUserId));
            for (Follow follow : follows) {
                String inboxKey = RedisConstants.FEED_KEY + follow.getUserId();
                Double score = stringRedisTemplate.opsForZSet().score(inboxKey, blogId.toString());
                if (score == null) {
                    stringRedisTemplate.opsForZSet().add(inboxKey, blogId.toString(), now);
                    repaired++;
                }
            }
        }
        return repaired;
    }
}
