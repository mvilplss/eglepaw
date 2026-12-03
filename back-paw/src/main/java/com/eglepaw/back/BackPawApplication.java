package com.eglepaw.back;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.eglepaw.back.mapper")
public class BackPawApplication {

    public static void main(String[] args) {
        SpringApplication.run(BackPawApplication.class, args);
    }
}
