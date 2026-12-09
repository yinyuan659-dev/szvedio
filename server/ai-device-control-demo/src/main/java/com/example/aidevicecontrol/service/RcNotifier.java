package com.example.aidevicecontrol.service;

import java.util.Map;

/**
 * 给某台电脑推一条远程控制消息（线上发到 /topic/pc/{pcDeviceId}/rc，只有那台电脑自己能订阅）。
 * 抽成接口是为了 RemoteControlService 的单元测试能直接看到「给谁发了什么」。
 */
public interface RcNotifier {

    void send(String pcDeviceId, Map<String, Object> message);
}
