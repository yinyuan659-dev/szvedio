package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.OtgTrialService;
import com.example.aidevicecontrol.service.StreamIpConfigService;
import com.example.aidevicecontrol.service.TrialTimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 电脑重连时常常是「新连接先握手，旧连接过一会儿才断」。旧连接断开不能删在线标记（那是新连接刚写的），
 * 否则这台电脑明明连着却被当成不在线——远程控制报「对方不在线」（2026-12-11 实测）。
 */
class WebSocketDisconnectListenerOnlineTest {

    private static final String PC = "PC_TEST0001";
    private static final String USER = "tester";

    private RedisTemplate<String, String> redis;
    private ValueOperations<String, String> ops;
    private WebSocketDisconnectListener listener;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(RedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get("pc:online:" + PC)).thenReturn("main");
        listener = new WebSocketDisconnectListener(mock(SimpMessagingTemplate.class), mock(TrialTimeService.class),
                mock(OtgTrialService.class), mock(StreamIpConfigService.class), mock(DeviceStateService.class), redis);
    }

    private SessionDisconnectEvent mainDisconnect(String connToken) {
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("username", USER);
        attrs.put("clientType", "main");
        attrs.put("pcDeviceId", PC);
        attrs.put("pcWatchDeviceId", "");
        if (connToken != null) {
            attrs.put("connToken", connToken);
        }
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.DISCONNECT);
        accessor.setSessionId("s1");
        accessor.setSessionAttributes(attrs);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return new SessionDisconnectEvent(this, message, "s1", CloseStatus.NORMAL);
    }

    @Test
    void olderConnectionClosingKeepsTheOnlineMarks() {
        when(ops.get("pc:online:conn:" + PC + ":main")).thenReturn("token-of-the-newer-connection");

        listener.handleSessionDisconnect(mainDisconnect("token-of-the-older-connection"));

        verify(redis, never()).delete(anyString());
    }

    @Test
    void latestConnectionClosingClearsTheOnlineMarks() {
        when(ops.get("pc:online:conn:" + PC + ":main")).thenReturn("token-a");

        listener.handleSessionDisconnect(mainDisconnect("token-a"));

        verify(redis).delete("pc:online:main:" + PC);
        verify(redis).delete("pc:online:" + PC);
        verify(redis).delete("pc:login:" + USER);
    }

    @Test
    void connectionWithoutTokenIsHandledAsBefore() {
        when(ops.get("pc:online:conn:" + PC + ":main")).thenReturn("token-of-some-connection");

        listener.handleSessionDisconnect(mainDisconnect(null));

        verify(redis).delete("pc:online:main:" + PC);
    }

    @Test
    void noRecordOfLatestConnectionIsHandledAsBefore() {
        when(ops.get("pc:online:conn:" + PC + ":main")).thenReturn(null);

        listener.handleSessionDisconnect(mainDisconnect("token-a"));

        verify(redis).delete("pc:online:main:" + PC);
    }
}
