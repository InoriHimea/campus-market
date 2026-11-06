import java.io.Console;
import java.sql.*;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Offline demo-only account recovery. Never accepts passwords as arguments. */
public class DemoAccounts {
    static final Map<String,String> ROLES = Map.of("admin","SUPER","reviewer","REVIEWER","support","SUPPORT","zhangsan","NONE","lisi","NONE","wangwu","NONE","zhaoliu","NONE");
    public static void main(String[] args) throws Exception {
        Console console = System.console();
        if (console == null) throw new IllegalStateException("Interactive terminal required; stdin/password files are not supported");
        if (args.length != 1 || !ROLES.containsKey(args[0])) throw new IllegalArgumentException("Choose: admin reviewer support zhangsan lisi wangwu zhaoliu");
        String username = args[0];
        if (!"STOPPED".equals(console.readLine("Stop the application first. Type STOPPED to confirm: "))) return;
        char[] first = console.readPassword("New password (12+ characters, at most 72 UTF-8 bytes): ");
        char[] second = console.readPassword("Repeat password: ");
        String hash;
        try {
            if (first == null || second == null || !Arrays.equals(first, second)) throw new IllegalArgumentException("Passwords do not match");
            String raw = new String(first);
            if (raw.length() < 12 || raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) throw new IllegalArgumentException("Password length outside supported range");
            hash = new BCryptPasswordEncoder().encode(raw);
        } finally {
            if (first != null) Arrays.fill(first, '\0');
            if (second != null) Arrays.fill(second, '\0');
        }
        String url = System.getenv().getOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:55433/campus_market");
        String user = System.getenv().getOrDefault("DB_USER", "postgres");
        try (Connection c = DriverManager.getConnection(url, user, System.getenv().getOrDefault("DB_PASSWORD", ""))) {
            c.setAutoCommit(false);
            try {
                long id;
                String role = ROLES.get(username);
                try (PreparedStatement s = c.prepareStatement("INSERT INTO users(username,password_hash,nickname,role,admin_role,enabled) VALUES (?,?,?,?,?,?) ON CONFLICT(username) DO UPDATE SET password_hash=EXCLUDED.password_hash RETURNING id")) {
                    s.setString(1, username); s.setString(2, hash); s.setString(3, username);
                    s.setString(4, role.equals("NONE") ? "USER" : "ADMIN"); s.setString(5, role); s.setBoolean(6, !username.equals("zhaoliu"));
                    try(ResultSet r=s.executeQuery()) { r.next(); id=r.getLong(1); }
                }
                try (PreparedStatement s=c.prepareStatement("DELETE FROM login_attempts WHERE username=?")) {s.setString(1,username);s.executeUpdate();}
                try (PreparedStatement s=c.prepareStatement("INSERT INTO audit_logs(operator_id,operator_name,action,target_type,target_id,detail) VALUES (0,'offline-demo-console','DEMO_PASSWORD_RESET','USER',?,'Interactive offline demo account recovery')")) {s.setLong(1,id);s.executeUpdate();}
                c.commit();
                console.printf("Account %s updated. Existing roles, enabled state and seller eligibility preserved. Restart the application.\n",username);
            } catch(Exception e) {c.rollback();throw e;}
        }
    }
}
