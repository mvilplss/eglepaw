package com.eglepaw.back.gateway;

/**
 * 设备握手上报的完整信息。新字段(型号/系统/网络等)由新版 App 通过握手头上报,
 * 旧版 App 未上报时对应字段为 null, 后端保留库中原值。
 */
public record DeviceConnectInfo(
        long tokenId,
        String deviceId,
        String name,
        String country,
        String androidId,
        String osVersion,
        String model,
        String appVersion,
        String network,
        Double latitude,
        Double longitude
) {
}
