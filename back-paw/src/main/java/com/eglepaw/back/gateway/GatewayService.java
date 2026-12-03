package com.eglepaw.back.gateway;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.entity.Device;
import com.eglepaw.back.entity.DeviceToken;
import com.eglepaw.back.mapper.DeviceMapper;
import com.eglepaw.back.mapper.DeviceTokenMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 网关与持久层的衔接: 设备 upsert、在线时间维护。
 */
@Service
public class GatewayService {

    private static final Logger log = LoggerFactory.getLogger(GatewayService.class);

    private final DeviceMapper deviceMapper;
    private final DeviceTokenMapper deviceTokenMapper;

    public GatewayService(DeviceMapper deviceMapper, DeviceTokenMapper deviceTokenMapper) {
        this.deviceMapper = deviceMapper;
        this.deviceTokenMapper = deviceTokenMapper;
    }

    public void onDeviceConnect(DeviceConnectInfo info) {
        LocalDateTime now = LocalDateTime.now();
        try {
            Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                    .eq(Device::getDeviceId, info.deviceId())
                    .last("LIMIT 1"));
            if (device == null) {
                device = new Device();
                device.setDeviceId(info.deviceId());
                device.setName(info.name());
                device.setCountry(info.country());
                applyReportedFacts(device, info);
                device.setLastTokenId(info.tokenId());
                device.setLastOnlineTime(now);
                deviceMapper.insert(device);
            } else {
                device.setName(info.name());
                device.setCountry(info.country());
                applyReportedFacts(device, info);
                device.setLastTokenId(info.tokenId());
                device.setLastOnlineTime(now);
                deviceMapper.updateById(device);
            }
            DeviceToken token = new DeviceToken();
            token.setId(info.tokenId());
            token.setLastOnlineTime(now);
            deviceTokenMapper.updateById(token);
        } catch (Exception e) {
            // 注册信息落库失败不中断连接, 在线状态仍以内存注册表为准
            log.error("failed to persist device connect: deviceId={}, tokenId={}",
                    info.deviceId(), info.tokenId(), e);
        }
    }

    /** 仅在新版 App 上报了对应字段时更新, 旧版未上报则保留库中原值。 */
    private void applyReportedFacts(Device device, DeviceConnectInfo info) {
        if (info.androidId() != null) device.setAndroidId(info.androidId());
        if (info.osVersion() != null) device.setOsVersion(info.osVersion());
        if (info.model() != null) device.setModel(info.model());
        if (info.appVersion() != null) device.setAppVersion(info.appVersion());
        if (info.network() != null) device.setNetwork(info.network());
        if (info.latitude() != null) device.setLatitude(info.latitude());
        if (info.longitude() != null) device.setLongitude(info.longitude());
    }

    public void onDeviceDisconnect(long tokenId, String deviceId) {
        try {
            Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                    .eq(Device::getDeviceId, deviceId)
                    .last("LIMIT 1"));
            if (device != null) {
                device.setLastOnlineTime(LocalDateTime.now());
                deviceMapper.updateById(device);
            }
        } catch (Exception e) {
            log.warn("failed to persist device disconnect: deviceId={}", deviceId, e);
        }
    }
}
