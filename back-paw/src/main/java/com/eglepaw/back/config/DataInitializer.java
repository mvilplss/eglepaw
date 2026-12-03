package com.eglepaw.back.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.entity.User;
import com.eglepaw.back.mapper.UserMapper;
import com.eglepaw.back.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 首次启动初始化默认管理员账号 admin/admin123。
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserMapper userMapper;
    private final AuthService authService;

    public DataInitializer(UserMapper userMapper, AuthService authService) {
        this.userMapper = userMapper;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>());
        if (count != null && count > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername("admin");
        admin.setPassword(authService.encodePassword("admin123"));
        admin.setNickname("管理员");
        admin.setStatus(1);
        userMapper.insert(admin);
        log.info("default admin account created: admin/admin123");
    }
}
