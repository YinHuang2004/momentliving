package com.momentliving.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feed fan-out MQ 拓扑：发布事件经 DirectExchange 投递到 fan-out 队列，
 * 消费者异步遍历粉丝写 ZSet 收件箱；重试耗尽死信到 DLX 队列人工兜底。
 */
@Configuration
public class BlogRabbitConfig {

    public static final String BLOG_FEED_EXCHANGE = "blog.feed.exchange";
    public static final String BLOG_FEED_QUEUE = "blog.feed.queue";
    public static final String BLOG_FEED_ROUTING_KEY = "blog.feed.fanout";

    public static final String BLOG_FEED_DLX_EXCHANGE = "blog.feed.dlx.exchange";
    public static final String BLOG_FEED_DLX_QUEUE = "blog.feed.dlx.queue";
    public static final String BLOG_FEED_DLX_ROUTING_KEY = "blog.feed.dlx";

    @Bean
    public DirectExchange blogFeedExchange() {
        return new DirectExchange(BLOG_FEED_EXCHANGE, true, false);
    }

    @Bean
    public Queue blogFeedQueue() {
        return QueueBuilder.durable(BLOG_FEED_QUEUE)
                .deadLetterExchange(BLOG_FEED_DLX_EXCHANGE)
                .deadLetterRoutingKey(BLOG_FEED_DLX_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding blogFeedBinding() {
        return BindingBuilder.bind(blogFeedQueue())
                .to(blogFeedExchange()).with(BLOG_FEED_ROUTING_KEY);
    }

    @Bean
    public DirectExchange blogFeedDlxExchange() {
        return new DirectExchange(BLOG_FEED_DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue blogFeedDlxQueue() {
        return QueueBuilder.durable(BLOG_FEED_DLX_QUEUE).build();
    }

    @Bean
    public Binding blogFeedDlxBinding() {
        return BindingBuilder.bind(blogFeedDlxQueue())
                .to(blogFeedDlxExchange()).with(BLOG_FEED_DLX_ROUTING_KEY);
    }

    @Bean
    public MessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
