package com.momentliving.service.captcha;

import com.momentliving.exception.BadRequestException;
import com.momentliving.vo.CaptchaVO;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 验证码发送路由：Spring 注入所有 CaptchaSender 实现（容器即工厂），按 channel 分发。
 * 与登录侧 UserServiceImpl 的 Map&lt;LoginType, LoginStrategy&gt; 同构。
 */
@Service
public class CaptchaSendService {

    private final Map<String, CaptchaSender> senderMap;

    public CaptchaSendService(List<CaptchaSender> senders) {
        this.senderMap = senders.stream()
                .collect(Collectors.toMap(CaptchaSender::channel, Function.identity()));
    }

    public CaptchaVO send(String channel, String target) {
        CaptchaSender sender = senderMap.get(channel);
        if (sender == null) {
            throw new BadRequestException("不支持的验证码渠道: " + channel);
        }
        return sender.send(target);
    }
}
