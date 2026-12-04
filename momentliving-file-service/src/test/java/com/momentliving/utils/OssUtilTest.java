package com.momentliving.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OssUtilTest {
    @Test
    void onlyExtractsKeysFromConfiguredBucket() {
        OssUtil util = new OssUtil();
        util.setEndpoint("oss-cn-hangzhou.aliyuncs.com");
        util.setBucketName("momentliving-images");
        util.setUrlPrefix("https://cdn.example.com");

        assertEquals("blogs/1/2/a.png",
                util.extractObjectKey("https://cdn.example.com/blogs/1/2/a.png"));
        assertThrows(IllegalArgumentException.class,
                () -> util.extractObjectKey("https://attacker.example.com/blogs/1/2/a.png"));
    }
}
