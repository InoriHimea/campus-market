package com.campus.market.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 开启定时任务（订单超时扫描）。 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
