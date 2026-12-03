package com.eglepaw.back.gateway;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 设备主动上报事件(events/device 通知)的下游消费者。
 * 企微自动化平台通过它接收 op 结果与通知触发。
 */
public interface WecomEventSink {

    /**
     * @param deviceId 事件来源设备
     * @param params   事件负载 {type, timestamp, payload}
     */
    void onDeviceEvent(String deviceId, JsonNode params);
}
