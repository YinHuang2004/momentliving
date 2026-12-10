package com.momentliving.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.momentliving.api.client.UserClient;
import com.momentliving.entity.Blog;
import com.momentliving.mapper.BlogCommentsMapper;
import com.momentliving.mapper.BlogFavoriteMapper;
import com.momentliving.mapper.BlogMapper;
import com.momentliving.mapper.FollowMapper;
import com.momentliving.result.Result;
import com.momentliving.vo.BlogVO;
import com.momentliving.vo.UserVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BlogServiceImplTest {

    @Mock
    private BlogMapper blogMapper;
    @Mock
    private BlogCommentsMapper blogCommentsMapper;
    @Mock
    private BlogFavoriteMapper blogFavoriteMapper;
    @Mock
    private FollowMapper followMapper;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private UserClient userClient;

    @InjectMocks
    private BlogServiceImpl blogService;

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void queryHotBlogShouldBatchAuthorsInsteadOfCallingUserServicePerBlog() {
        Blog first = blog(1L, 10L, "第一篇");
        Blog second = blog(2L, 20L, "第二篇");
        Blog third = blog(3L, 10L, "第三篇");
        Page<Blog> page = new Page<>();
        page.setRecords(List.of(first, second, third));
        when(blogMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);
        when(userClient.selectUsersByIdsOrdered(List.of(10L, 20L))).thenReturn(Result.success(List.of(
                UserVO.builder().id(10L).nickName("小明").images("a.jpg").build(),
                UserVO.builder().id(20L).nickName("小红").images("b.jpg").build()
        )));

        List<BlogVO> result = blogService.queryHotBlog(1, 10);

        assertThat(result).extracting(BlogVO::getName)
                .containsExactly("小明", "小红", "小明");
        assertThat(result).extracting(BlogVO::getAuthorImages)
                .containsExactly("a.jpg", "b.jpg", "a.jpg");

        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(userClient).selectUsersByIdsOrdered(idsCaptor.capture());
        assertThat(idsCaptor.getValue()).containsExactly(10L, 20L);
        verify(userClient, never()).getUserInfo(any());
    }

    private Blog blog(Long id, Long userId, String title) {
        Blog blog = new Blog();
        blog.setId(id);
        blog.setUserId(userId);
        blog.setTitle(title);
        return blog;
    }
}
