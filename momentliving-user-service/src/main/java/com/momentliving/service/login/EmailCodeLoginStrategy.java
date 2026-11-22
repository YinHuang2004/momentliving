package com.momentliving.service.login;

import com.momentliving.constant.MessageConstant;
import com.momentliving.dto.LoginFormDTO;
import com.momentliving.entity.User;
import com.momentliving.exception.BadRequestException;
import com.momentliving.mapper.UserMapper;
import com.momentliving.service.captcha.CaptchaService;
import com.momentliving.utils.RegexUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

@Component
public class EmailCodeLoginStrategy implements LoginStrategy {

    @Resource
    private UserMapper userMapper;
    @Resource
    private CaptchaService captchaService;
    @Resource
    private UserRegistrar userRegistrar;

    @Override
    public LoginType supportType() {
        return LoginType.EMAIL;
    }

    @Override
    public User authenticate(LoginFormDTO dto) {
        String email = dto.getEmail();
        if (RegexUtils.isEmailInvalid(email)) {
            throw new BadRequestException(MessageConstant.EMAIL_FORMAT_ERROR);
        }
        // 取码→比对→删码：公共组件一步完成
        captchaService.verifyAndConsume(email, dto.getCode());
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        if (user == null) {
            user = userRegistrar.registerByEmail(email);   // 邮箱首次登录自动注册
        }
        return user;
    }
}