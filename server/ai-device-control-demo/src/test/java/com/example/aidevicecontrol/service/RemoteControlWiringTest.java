package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.controller.RemoteControlController;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.RemoteControlDeviceRepository;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.ws.RemoteControlWsController;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 远程控制这几个 Bean 互相依赖（Service 要 RcNotifier = WsController，WsController 又要 Service）。
 * Spring Boot 默认禁止循环依赖，接错了后端起不来——这里按同样的设置（不允许循环引用）把它们装一遍。
 */
class RemoteControlWiringTest {

    @Test
    void beansWireUpWithoutCircularReferenceSupport() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.setAllowCircularReferences(false);
            SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
            RedisTemplate<?, ?> redisMock = mock(RedisTemplate.class);
            org.mockito.Mockito.doReturn(mock(org.springframework.data.redis.core.ValueOperations.class))
                    .when(redisMock).opsForValue();
            RootBeanDefinition redis = new RootBeanDefinition(RedisTemplate.class, () -> redisMock);
            redis.setTargetType(ResolvableType.forClassWithGenerics(RedisTemplate.class, String.class, String.class));
            ctx.registerBeanDefinition("redisTemplate", redis);
            // 线上同时有两个 Redis 模板：RedisConfig 的 redisTemplate 和 Spring Boot 自带的 stringRedisTemplate。
            // 只按 RedisTemplate<String,String> 要会撞（12-10 部署时 green 起不来就是这个），所以这里两个都放。
            StringRedisTemplate stringRedisMock = mock(StringRedisTemplate.class);
            org.mockito.Mockito.doReturn(mock(org.springframework.data.redis.core.ValueOperations.class))
                    .when(stringRedisMock).opsForValue();
            ctx.registerBeanDefinition("stringRedisTemplate",
                    new RootBeanDefinition(StringRedisTemplate.class, () -> stringRedisMock));
            // 外部依赖用现成的替身对象（registerSingleton：不再对替身做 @Value / @Autowired 注入）
            var bf = ctx.getBeanFactory();
            bf.registerSingleton("simpMessagingTemplate", template);
            bf.registerSingleton("remoteControlDeviceRepository", mock(RemoteControlDeviceRepository.class));
            bf.registerSingleton("remoteControlBindingRepository",
                    mock(com.example.aidevicecontrol.repository.RemoteControlBindingRepository.class));
            bf.registerSingleton("pcAccountDeviceRepository", mock(PcAccountDeviceRepository.class));
            bf.registerSingleton("streamIpConfigRepository", mock(StreamIpConfigRepository.class));
            bf.registerSingleton("srtNodeRepository", mock(SrtNodeRepository.class));
            bf.registerSingleton("userRepository", mock(UserRepository.class));
            bf.registerSingleton("jwtUtil", mock(JwtUtil.class));
            bf.registerSingleton("tokenRevocationService", mock(TokenRevocationService.class));
            bf.registerSingleton("systemConfigService", mock(SystemConfigService.class));
            bf.registerSingleton("pcSecurityService", mock(PcSecurityService.class));
            ctx.register(RedisRcStateStore.class, TodeskNodeService.class, TodeskTurnService.class, RemoteControlService.class,
                    RemoteControlWsController.class, RemoteControlController.class,
                    com.example.aidevicecontrol.controller.TodeskAdminController.class);
            ctx.refresh();

            assertSame(ctx.getBean(RemoteControlWsController.class), ctx.getBean(RcNotifier.class));
            // 推送真的落到 /topic/pc/{pcDeviceId}/rc
            ctx.getBean(RcNotifier.class).send("PC_X", Map.of("type", "bye"));
            verify(template).convertAndSend(eq("/topic/pc/PC_X/rc"), anyString());
            // 信令入口能走到 Service（会话不存在 → 回一条 bye 给发的人）
            ctx.getBean(RemoteControlService.class).signal("u", "PC_Y", Map.of("sessionId", "nope", "type", "ping"));
            verify(template).convertAndSend(eq("/topic/pc/PC_Y/rc"), anyString());
            // 一台 ToDesk 节点都没勾时也有公共 STUN 兜底
            List<Map<String, Object>> ice = ctx.getBean(RemoteControlService.class).iceServers("0123456789abcdef");
            assertSame(false, ice.isEmpty());
        }
    }
}
