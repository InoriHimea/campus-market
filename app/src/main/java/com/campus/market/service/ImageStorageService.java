package com.campus.market.service;

import com.campus.market.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** 商品图片存本地磁盘。文件名由服务端生成(UUID+扩展名)，扩展名由文件头魔数决定，不信任客户端文件名/Content-Type。 */
@Service
public class ImageStorageService {

    public static final int MAX_IMAGES = 3;
    public static final long MAX_BYTES = 3L * 1024 * 1024;

    private final Path root;

    public ImageStorageService(AppProperties props) throws IOException {
        this.root = Path.of(props.getUploadDir()).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    public Path getRoot() { return root; }

    /** 过滤掉空文件，校验数量/大小/格式后落盘，返回保存的文件名列表。 */
    public List<String> storeAll(List<MultipartFile> files) {
        List<MultipartFile> real = files == null ? List.of() : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (real.size() > MAX_IMAGES) {
            throw new BusinessException("最多上传 " + MAX_IMAGES + " 张图片");
        }
        List<String> saved = new ArrayList<>();
        try {
            for (MultipartFile f : real) {
                saved.add(store(f));
            }
        } catch (RuntimeException e) {
            deleteQuietly(saved);
            throw e;
        }
        return saved;
    }

    private String store(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException("单张图片不能超过 3MB");
        }
        try {
            byte[] head = new byte[12];
            int n;
            try (InputStream in = file.getInputStream()) {
                n = in.readNBytes(head, 0, head.length);
            }
            String ext = detectExtension(head, n);
            if (ext == null) {
                throw new BusinessException("仅支持 JPG / PNG / GIF / WEBP 图片");
            }
            String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, root.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
            return name;
        } catch (IOException e) {
            throw new IllegalStateException("图片保存失败", e);
        }
    }

    static String detectExtension(byte[] h, int n) {
        if (n >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) return "jpg";
        if (n >= 8 && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "png";
        if (n >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        if (n >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        return null;
    }

    /** 写入服务端生成的文件(种子数据用)。 */
    public String storeBytes(byte[] data, String ext) throws IOException {
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Files.write(root.resolve(name), data);
        return name;
    }

    public void deleteQuietly(List<String> names) {
        for (String n : names) {
            try {
                Files.deleteIfExists(root.resolve(n).normalize());
            } catch (IOException ignored) {
                // 清理失败不影响业务结果
            }
        }
    }
}
