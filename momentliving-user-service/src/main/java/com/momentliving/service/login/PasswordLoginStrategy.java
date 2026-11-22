package com.momentliving.service.login;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.momentliving.dto.LoginFormDTO;
import com.momentliving.entity.User;
import com.momentliving.exception.BadRequestException;
import com.momentliving.mapper.UserMapper;
import jakarta.annotation.Resource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class PasswordLoginStrategy implements LoginStrategy {

    @Resource
    private UserMapper userMapper;
    @Resource
    private BCryptPasswordEncoder passwordEncoder;

    @Override
    public LoginType supportType() {
        return LoginType.PASSWORD;
    }

    @Override
    public User authenticate(LoginFormDTO dto) {
        String account = dto.getAccount();
        if (StrUtil.isBlank(account) || StrUtil.isBlank(dto.getPassword())) {
            throw new BadRequestException("请输入账号和密码");
        }
        // 账号兼容手机号或邮箱：简单按 @ 判定（如以后有更复杂账号体系，再抽"账号解析器"）
        LambdaQueryWrapper<User> wrapper = account.contains("@")
                ? new LambdaQueryWrapper<User>().eq(User::getEmail, account)
                : new LambdaQueryWrapper<User>().eq(User::getPhone, account);
        User user = userMapper.selectOne(wrapper);
        // ★ 安全要点：用户不存在 / 未设置过密码（纯验证码注册）/ 密码错误，统一报同一句话。
        //   区分"用户不存在"和"密码错误"会让攻击者批量探测哪些手机号/邮箱注册过（账号枚举）。
        //   代价是真实用户提示不够精准——安全与体验的取舍，登录安全设计里统一选安全。
        if (user == null || StrUtil.isBlank(user.getPassword())
                || !passwordEncoder.matches(dto.getPassword(), user.getPassword())) {
            throw new BadRequestException("账号或密码错误");
        }
        return user;
    }
}