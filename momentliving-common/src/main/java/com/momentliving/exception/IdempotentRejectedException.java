package com.momentliving.exception;

/**
 * 幂等抢占失败：同一业务操作在防重复窗口内重复发起。
 *
 * <p>继承 {@link BadRequestException} 以复用各服务已有的全局异常处理器
 * （HTTP 400 + 统一 Result 结构）；支付回调通道（PayNotifyController）另有
 * 独立 ExceptionHandler 会把它包装为纯文本返回，渠道侧收到非 success 会按梯度重试，
 * 语义安全。
 */
public class IdempotentRejectedException extends BadRequestException {

    public IdempotentRejectedException(String msg) {
        super(msg);
    }
}
