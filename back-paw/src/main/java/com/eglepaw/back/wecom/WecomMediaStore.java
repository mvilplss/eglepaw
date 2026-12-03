package com.eglepaw.back.wecom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * DB 通道媒体落盘: base64 字节写到本地目录, 文件名 <rid>_<md5前8>.<按mime的扩展名>。
 */
@Service
public class WecomMediaStore {

    private final Path baseDir;

    public WecomMediaStore(@Value("${wecom.media-dir:data/wecom/media}") String baseDir) {
        this.baseDir = Path.of(baseDir);
    }

    /** @return 保存后的文件名(不含路径), 失败返回 null */
    public String save(long rid, String md5, String mime, String base64) {
        if (base64 == null || base64.isEmpty()) {
            return null;
        }
        try {
            Files.createDirectories(baseDir);
            byte[] bytes = Base64.getDecoder().decode(base64);
            String name = rid + "_" + (md5 == null || md5.isEmpty() ? "" : md5.substring(0, 8)) + ext(mime);
            Files.write(baseDir.resolve(name), bytes);
            return name;
        } catch (IllegalArgumentException | IOException | StringIndexOutOfBoundsException e) {
            return null;
        }
    }

    public Path resolve(String fileName) {
        // 防路径穿越: 只取文件名
        return baseDir.resolve(Path.of(fileName).getFileName().toString());
    }

    public String contentType(String fileName) {
        String n = fileName.toLowerCase();
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".silk")) return "audio/silk";
        return "application/octet-stream";
    }

    private String ext(String mime) {
        if (mime == null) return ".bin";
        return switch (mime) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            case "image/gif" -> ".gif";
            case "audio/silk" -> ".silk";
            default -> ".bin";
        };
    }
}
