package com.momentliving.consumer;

import com.momentliving.config.BlogRabbitConfig;
import com.momentliving.event.BlogFeedEvent;
import com.momentliving.service.BlogService;
import com.rabbitmq.client.Channel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * Feed fan-out 消费者：接收发布事件，异步遍历粉丝写 ZSet 收件箱，手动 ACK。
 * 异常抛出交容器重试（3 次），耗尽后经队列 DLX 进入人工兜底，不丢事件。
 */
@Slf4j
@Component
public class BlogFeedConsumer {

    @Resource
    private BlogService blogService;

    @RabbitListener(queues = BlogRabbitConfig.BLOG_FEED_QUEUE)
    public void handleFeedEvent(BlogFeedEvent event, Message message, Channel channel) {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            blogService.fanOutToFollowers(event.getBlogId(), event.getAuthorId());
            channel.basicAck(deliveryTag, false);
            log.info("Feed fan-out 完成，blogId={}, authorId={}",
                    event.getBlogId(), event.getAuthorId());
        } catch (Exception e) {
            log.error("Feed fan-out 异常，交容器重试，blogId={}", event.getBlogId(), e);
            throw new IllegalStateException("Feed fan-out 失败，blogId=" + event.getBlogId(), e);
        }
    }
}
