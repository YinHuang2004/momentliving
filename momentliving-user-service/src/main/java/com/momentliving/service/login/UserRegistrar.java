package com.momentliving.service.login;

import cn.hutool.core.util.RandomUtil;
import com.momentliving.constant.SystemConstants;
import com.momentliving.entity.User;
import com.momentliving.entity.UserInfo;
import com.momentliving.mapper.UserMapper;
import com.momentliving.service.UserInfoService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 验证码登录的自动注册：用户不存在时按登录标识创建 user 行并同步初始化 user_info 行。
 * （user_info 行必须同步创建，否则后续 PUT /user/info 的 updateById 匹配不到主键，资料保存静默失败）
 */
@Component
@Slf4j
public class UserRegistrar {

    @Resource
    private UserMapper userMapper;
    @Resource
    private UserInfoService userInfoService;

    public User registerByEmail(String email) {
        return register(email, null);
    }

    public User registerByPhone(String phone) {
        return register(null, phone);
    }

    private User register(String email, String phone) {
        log.info("自动注册新用户，email={}，phone={}", email, phone);
        String nickName = SystemConstants.USER_NICK_NAME_PREFIX + RandomUtil.randomString(10);
        User user = User.builder().email(email).phone(phone == null ? "" : phone).nickName(nickName).build();
        userMapper.insert(user);
        initUserInfo(user.getId());
        return user;
    }

    private void initUserInfo(Long userId) {
        UserInfo info = new UserInfo();
        info.setUserId(userId);
        info.setFans(0);
        info.setFollowee(0);
        info.setCredits(0);
        userInfoService.save(info);
    }
}