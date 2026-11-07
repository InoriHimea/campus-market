package com.campus.market;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CampusMarketApplication {

    /** 业务时间统一按北京时间记录与比较。数据库列为不带时区的 TIMESTAMP，JDBC 也按此时区读写。 */
    public static final String ZONE = "Asia/Shanghai";

    public static void main(String[] args) {
        // 代码里大量使用 LocalDateTime.now()（实体默认值、订单、支付、超时扫描），它取 JVM 默认时区。
        // 在启动入口统一固定，部署机器是 UTC 也不会与按 Asia/Shanghai 计算的时间差 8 小时。
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE));
        SpringApplication.run(CampusMarketApplication.class, args);
    }
}
