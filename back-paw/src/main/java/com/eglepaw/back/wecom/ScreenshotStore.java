package com.eglepaw.back.wecom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * 任务执行截图留证: base64 PNG 落盘到本地目录, 文件名即任务ID。
 */
@Service
public class ScreenshotStore {

    private final Path baseDir;

    public ScreenshotStore(@Value("${wecom.screenshot-dir:data/wecom/screenshots}") String baseDir) {
        this.baseDir = Path.of(baseDir);
    }

    /** @return 保存后的文件名(不含路径), 失败返回 null(截图失败不应影响任务闭环) */
    public String save(String taskId, String base64Png) {
        if (base64Png == null || base64Png.isEmpty()) {
            return null;
        }
        try {
            Files.createDirectories(baseDir);
            byte[] bytes = Base64.getDecoder().decode(base64Png);
            String name = taskId + ".png";
            Files.write(baseDir.resolve(name), bytes);
            return name;
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }

    public Path resolve(String fileName) {
        // 防路径穿越: 只取文件名
        return baseDir.resolve(Path.of(fileName).getFileName().toString());
    }
}
