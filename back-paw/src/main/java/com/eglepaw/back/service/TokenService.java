package com.eglepaw.back.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.dto.PageResult;
import com.eglepaw.back.dto.TokenCreated;
import com.eglepaw.back.dto.TokenItem;
import com.eglepaw.back.entity.Device;
import com.eglepaw.back.entity.DeviceToken;
import com.eglepaw.back.gateway.ConnectionRegistry;
import com.eglepaw.back.mapper.DeviceMapper;
import com.eglepaw.back.mapper.DeviceTokenMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;

import java.security.SecureRandom;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class TokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final DeviceTokenMapper deviceTokenMapper;
    private final DeviceMapper deviceMapper;
    private final ConnectionRegistry registry;

    public TokenService(DeviceTokenMapper deviceTokenMapper, DeviceMapper deviceMapper,
                        ConnectionRegistry registry) {
        this.deviceTokenMapper = deviceTokenMapper;
        this.deviceMapper = deviceMapper;
        this.registry = registry;
    }

    public TokenCreated create(String name) {
        String rawToken = "ep-" + randomHex(32);
        DeviceToken token = new DeviceToken();
        token.setName(name);
        token.setToken(rawToken);
        token.setStatus(1);
        deviceTokenMapper.insert(token);
        return new TokenCreated(token.getId(), token.getName(), rawToken);
    }

    public PageResult<TokenItem> page(long page, long pageSize, Integer status) {
        Page<DeviceToken> result = deviceTokenMapper.selectPage(new Page<>(page, pageSize),
                new LambdaQueryWrapper<DeviceToken>()
                        .eq(status != null, DeviceToken::getStatus, status)
                        .orderByDesc(DeviceToken::getId));

        Map<Long, String> onlineByToken = registry.onlineTokenToDevice();
        Map<String, Device> devicesById = deviceMapper.selectList(null).stream()
                .collect(Collectors.toMap(Device::getDeviceId, Function.identity(), (a, b) -> a));

        var items = result.getRecords().stream().map(token -> {
            String onlineDeviceId = onlineByToken.get(token.getId());
            Device device = onlineDeviceId != null ? devicesById.get(onlineDeviceId) : null;
            return new TokenItem(
                    token.getId(),
                    token.getName(),
                    token.getToken(),
                    token.getStatus(),
                    token.getLastOnlineTime(),
                    token.getCreateTime(),
                    onlineDeviceId,
                    device != null ? device.getName() : null);
        }).toList();
        return PageResult.of(items, result.getTotal(), result.getCurrent(), result.getSize());
    }

    public void updateStatus(long id, int status) {
        DeviceToken token = deviceTokenMapper.selectById(id);
        if (token == null) {
            throw new BusinessException(404, "令牌不存在");
        }
        if (status != 0 && status != 1) {
            throw new BusinessException(400, "状态值无效");
        }
        DeviceToken update = new DeviceToken();
        update.setId(id);
        update.setStatus(status);
        deviceTokenMapper.updateById(update);
        if (status == 0) {
            registry.kickByToken(id, CloseStatus.POLICY_VIOLATION.withReason("token disabled"));
        }
    }

    public void delete(long id) {
        DeviceToken token = deviceTokenMapper.selectById(id);
        if (token == null) {
            throw new BusinessException(404, "令牌不存在");
        }
        registry.kickByToken(id, CloseStatus.POLICY_VIOLATION.withReason("token deleted"));
        deviceTokenMapper.deleteById(id);
    }

    private static String randomHex(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(HEX[RANDOM.nextInt(HEX.length)]);
        }
        return sb.toString();
    }
}
