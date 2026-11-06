package com.campus.market.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String uploadDir = "./uploads";
    private final Seed seed = new Seed();
    private final Order order = new Order();
    private final Login login = new Login();
    private final Verify verify = new Verify();
    private final Item item = new Item();

    public String getUploadDir() { return uploadDir; }
    public void setUploadDir(String uploadDir) { this.uploadDir = uploadDir; }
    public Seed getSeed() { return seed; }
    public Order getOrder() { return order; }
    public Login getLogin() { return login; }
    public Verify getVerify() { return verify; }
    public Item getItem() { return item; }

    public static class Item {
        private int dailyRefreshLimit = 3;
        private Duration lifetime = Duration.ofDays(30);
        private Duration expireScanInterval = Duration.ofMinutes(1);
        private boolean expireScanEnabled = true;

        public int getDailyRefreshLimit() { return dailyRefreshLimit; }
        public void setDailyRefreshLimit(int value) { dailyRefreshLimit = value; }
        public Duration getLifetime() { return lifetime; }
        public void setLifetime(Duration value) { lifetime = value; }
        public Duration getExpireScanInterval() { return expireScanInterval; }
        public void setExpireScanInterval(Duration value) { expireScanInterval = value; }
        public boolean isExpireScanEnabled() { return expireScanEnabled; }
        public void setExpireScanEnabled(boolean value) { expireScanEnabled = value; }
    }

    public static class Seed {
        private boolean enabled = true;
        private String adminPassword = "";
        private String userPassword = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
        public String getUserPassword() { return userPassword; }
        public void setUserPassword(String userPassword) { this.userPassword = userPassword; }
    }

    /** 订单：待付款超时时长与扫描间隔。 */
    public static class Order {
        private Duration paymentTimeout = Duration.ofMinutes(30);
        private Duration expireScanInterval = Duration.ofMinutes(1);

        public Duration getPaymentTimeout() { return paymentTimeout; }
        public void setPaymentTimeout(Duration paymentTimeout) { this.paymentTimeout = paymentTimeout; }
        public Duration getExpireScanInterval() { return expireScanInterval; }
        public void setExpireScanInterval(Duration expireScanInterval) { this.expireScanInterval = expireScanInterval; }
    }

    /** 登录节流：连续失败次数上限与锁定时长。 */
    public static class Login {
        private int maxFailures = 5;
        private Duration lockDuration = Duration.ofMinutes(10);

        public int getMaxFailures() { return maxFailures; }
        public void setMaxFailures(int maxFailures) { this.maxFailures = maxFailures; }
        public Duration getLockDuration() { return lockDuration; }
        public void setLockDuration(Duration lockDuration) { this.lockDuration = lockDuration; }
    }

    /** 面交核销码：HMAC 密钥与每个码允许的错误次数。 */
    public static class Verify {
        private String secret = "";
        private int maxFailures = 5;

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public int getMaxFailures() { return maxFailures; }
        public void setMaxFailures(int maxFailures) { this.maxFailures = maxFailures; }
    }
}
