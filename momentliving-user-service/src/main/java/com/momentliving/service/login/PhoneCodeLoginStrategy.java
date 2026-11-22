package com.momentliving.service.login;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.momentliving.dto.LoginFormDTO;
import com.momentliving.entity.User;
import com.momentliving.exception.BadRequestException;
import com.momentliving.mapper.UserMapper;
import com.momentliving.service.captcha.CaptchaService;
import com.momentliving.utils.RegexUtils;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

@Component
public class PhoneCodeLoginStrategy implements LoginStrategy {

    @Resource
    private UserMapper userMapper;
    @Resource
    private CaptchaService captchaService;
    @Resource
    private UserRegistrar userRegistrar;

    @Override
    public LoginType supportType() {
        return LoginType.PHONE;
    }

    @Override
    public User authenticate(LoginFormDTO dto) {
        String phone = dto.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) {
            throw new BadRequestException("手机号格式错误");
        }
        captchaService.verifyAndConsume(phone, dto.getCode());
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, phone));
        if (user == null) {
            user = userRegistrar.registerByPhone(phone);   // 手机号首次登录自动注册
        }
        return user;
    }
}