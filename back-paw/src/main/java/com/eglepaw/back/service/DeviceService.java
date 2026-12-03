package com.eglepaw.back.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.dto.DeviceItem;
import com.eglepaw.back.dto.PageResult;
import com.eglepaw.back.entity.Device;
import com.eglepaw.back.gateway.ConnectionRegistry;
import com.eglepaw.back.mapper.DeviceMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.CloseStatus;

@Service
public class DeviceService {

    private final DeviceMapper deviceMapper;
    private final ConnectionRegistry registry;

    public DeviceService(DeviceMapper deviceMapper, ConnectionRegistry registry) {
        this.deviceMapper = deviceMapper;
        this.registry = registry;
    }

    public PageResult<DeviceItem> page(long page, long pageSize, String keyword) {
        String like = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<Device> result = deviceMapper.selectPage(new Page<>(page, pageSize),
                new LambdaQueryWrapper<Device>()
                        .and(like != null, wrapper -> wrapper
                                .like(Device::getDeviceId, like)
                                .or()
                                .like(Device::getName, like))
                        .orderByDesc(Device::getLastOnlineTime)
                        .orderByDesc(Device::getId));

        var items = result.getRecords().stream()
                .map(device -> toDeviceItem(device, registry.isDeviceOnline(device.getDeviceId())))
                .toList();
        return PageResult.of(items, result.getTotal(), result.getCurrent(), result.getSize());
    }

    public DeviceItem detail(long id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw new BusinessException(404, "设备不存在");
        }
        return toDeviceItem(device, registry.isDeviceOnline(device.getDeviceId()));
    }

    private DeviceItem toDeviceItem(Device device, boolean online) {
        return new DeviceItem(
                device.getId(),
                device.getDeviceId(),
                device.getName(),
                device.getCountry(),
                device.getAndroidId(),
                device.getOsVersion(),
                device.getModel(),
                device.getAppVersion(),
                device.getNetwork(),
                device.getLatitude(),
                device.getLongitude(),
                online,
                device.getLastOnlineTime(),
                device.getCreateTime());
    }

    public void delete(long id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw new BusinessException(404, "设备不存在");
        }
        registry.kickByDevice(device.getDeviceId(), CloseStatus.POLICY_VIOLATION.withReason("device deleted"));
        deviceMapper.deleteById(id);
    }
}
