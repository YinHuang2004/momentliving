package com.momentliving.event;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 笔记发布 Feed 事件：落库后发往 MQ，由消费者异步 fan-out 写粉丝收件箱。
 * 携带 authorId，消费者不依赖请求线程的登录上下文。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BlogFeedEvent implements Serializable {

    /** 新发布的笔记 ID */
    private Long blogId;

    /** 作者（被关注者）ID，用于查粉丝列表 */
    private Long authorId;
}
