package com.tripdesigner.identity;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 身份微服务入口。
 *
 * 迁移阶段只扫描认证、用户及其必需的公共基础设施，避免装载 AI、行程等核心服务 Bean。
 */
@SpringBootApplication(scanBasePackages = {
        "com.tripdesigner.auth",
        "com.tripdesigner.user",
        "com.tripdesigner.common.config",
        "com.tripdesigner.common.exception",
        "com.tripdesigner.common.logging",
        "com.tripdesigner.common.ratelimit",
        "com.tripdesigner.common.security"
})
@MapperScan("com.tripdesigner.user.infrastructure")
@EnableScheduling
public class IdentityServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentityServiceApplication.class, args);
    }
}
