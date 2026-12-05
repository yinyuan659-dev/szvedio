package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.service.CaptchaService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CaptchaServiceTest {

    final Map<String, String> store = new ConcurrentHashMap<>();
    CaptchaService svc;
    SystemConfigService cfg;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> store.get(i.<String>getArgument(0)));
        when(ops.getAndDelete(anyString())).thenAnswer(i -> store.remove(i.<String>getArgument(0)));
        doAnswer(i -> { store.put(i.getArgument(0), i.getArgument(1)); return null; })
                .when(ops).set(anyString(), anyString(), anyLong(), any());
        when(ops.increment(anyString())).thenAnswer(i -> {
            String k = i.getArgument(0);
            long v = Long.parseLong(store.getOrDefault(k, "0")) + 1;
            store.put(k, String.valueOf(v));
            return v;
        });
        cfg = mock(SystemConfigService.class);
        svc = new CaptchaService();
        ReflectionTestUtils.setField(svc, "redis", redis);
        ReflectionTestUtils.setField(svc, "systemConfigService", cfg);
        svc.init();
        ReflectionTestUtils.setField(svc, "minSolveMs", 0L);
    }

    @Test
    void solvedTooFastFailsAndIsBurned() throws Exception {
        ReflectionTestUtils.setField(svc, "minSolveMs", 1000L);
        Map<String, Object> c = svc.generate("1.2.3.4");
        String id = (String) c.get("captchaId");
        List<float[]> ans = answer(id);
        assertFalse(svc.verify(id, track(ans, 300, 180)), "领到就提交（< 1 秒）判不通过");
        assertFalse(store.keySet().stream().anyMatch(k -> k.contains(id)), "这张已作废，不能再试");
    }

    /** 从 Redis 里取出这张验证码的正确答案（百分比坐标 "x,y;x,y;…"） */
    @SuppressWarnings("unchecked")
    List<float[]> answer(String id) throws Exception {
        String v = store.entrySet().stream().filter(e -> e.getKey().contains(id) && !e.getKey().contains("issued:"))
                .findFirst().orElseThrow().getValue();
        Map<String, Object> m = new ObjectMapper().readValue(v, LinkedHashMap.class);
        List<float[]> pts = new ArrayList<>();
        for (String p : String.valueOf(m.get("percentage")).split(";")) {
            String[] xy = p.split(",");
            pts.add(new float[]{Float.parseFloat(xy[0]), Float.parseFloat(xy[1])});
        }
        return pts;
    }

    Map<String, Object> track(List<float[]> pts, int w, int h) {
        List<Map<String, Object>> list = new ArrayList<>();
        float t = 0;
        for (float[] p : pts) {
            t += 400;
            list.add(Map.of("x", p[0] * w, "y", p[1] * h, "t", t, "type", "click"));
        }
        long now = System.currentTimeMillis();
        Map<String, Object> m = new HashMap<>();
        m.put("bgImageWidth", w);
        m.put("bgImageHeight", h);
        m.put("startTime", now - 3000);
        m.put("stopTime", now);
        m.put("trackList", list);
        return m;
    }

    @Test
    void generateVerifyOnceAndSaveSample() throws Exception {
        Map<String, Object> c = svc.generate("1.2.3.4");
        assertNotNull(c);
        assertEquals("WORD_IMAGE_CLICK", c.get("type"));
        String id = (String) c.get("captchaId");
        List<float[]> ans = answer(id);
        assertTrue(ans.size() >= 2, "至少要点 2 个字");

        // 样图存一份看效果
        Path out = Path.of("target", "captcha-sample");
        Files.createDirectories(out);
        Files.write(out.resolve("background.jpg"), Base64.getDecoder().decode(((String) c.get("backgroundImage")).replaceFirst("^data:[^,]+,", "")));
        Files.write(out.resolve("template.png"), Base64.getDecoder().decode(((String) c.get("templateImage")).replaceFirst("^data:[^,]+,", "")));

        // 界面按 300x180 显示（原图一半），坐标按显示尺寸提交
        assertTrue(svc.verify(id, track(ans, 300, 180)));
        assertFalse(svc.verify(id, track(ans, 300, 180)), "同一个验证码只能用一次");
    }

    @Test
    void wrongOrderOrPositionFails() throws Exception {
        Map<String, Object> c = svc.generate("1.2.3.4");
        String id = (String) c.get("captchaId");
        List<float[]> ans = answer(id);
        List<float[]> reversed = new ArrayList<>(ans);
        Collections.reverse(reversed);
        assertFalse(svc.verify(id, track(reversed, 600, 360)));

        Map<String, Object> c2 = svc.generate("1.2.3.4");
        String id2 = (String) c2.get("captchaId");
        List<float[]> wrong = new ArrayList<>();
        for (float[] p : answer(id2)) wrong.add(new float[]{Math.min(1f, p[0] + 0.15f), p[1]});
        assertFalse(svc.verify(id2, track(wrong, 600, 360)));
        assertFalse(svc.verify("no-such-id", track(wrong, 600, 360)));
    }

    @Test
    void generationRateLimitedPerIp() {
        for (int i = 0; i < 30; i++) assertNotNull(svc.generate("9.9.9.9"));
        assertNull(svc.generate("9.9.9.9"));
        assertNotNull(svc.generate("8.8.8.8"));
    }

    @Test
    void typePickRespectsClientAbility() {
        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("slider");
        assertEquals(CaptchaService.WORD, svc.generate("1.1.1.1", null).get("type"), "老版本没带 types 只给文字点选");
        assertEquals(CaptchaService.SLIDER, svc.generate("1.1.1.1", "WORD_IMAGE_CLICK,SLIDER,MATH").get("type"));
        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("math");
        assertEquals(CaptchaService.MATH, svc.generate("1.1.1.1", "WORD_IMAGE_CLICK,SLIDER,MATH").get("type"));
        assertEquals(CaptchaService.WORD, svc.generate("1.1.1.1", "WORD_IMAGE_CLICK,SLIDER").get("type"), "不会数字计算 → 文字点选");
        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("random");
        Set<Object> seen = new HashSet<>();
        for (int i = 0; i < 25; i++) seen.add(svc.generate("2.2.2.2", "WORD_IMAGE_CLICK,SLIDER,MATH").get("type"));
        assertEquals(Set.of(CaptchaService.WORD, CaptchaService.SLIDER, CaptchaService.MATH), seen);
    }

    @SuppressWarnings("unchecked")
    float sliderAnswer(String id) throws Exception {
        String v = store.entrySet().stream().filter(e -> e.getKey().contains(id) && !e.getKey().contains("issued:"))
                .findFirst().orElseThrow().getValue();
        return Float.parseFloat(String.valueOf(new ObjectMapper().readValue(v, LinkedHashMap.class).get("percentage")));
    }

    Map<String, Object> slideTrack(float toX, int w, int h) {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(Map.of("x", 0f, "y", 0f, "t", 0f, "type", "down"));
        for (int i = 1; i <= 10; i++) list.add(Map.of("x", toX * i / 10, "y", (float) (i % 3), "t", 60f * i, "type", "move"));
        list.add(Map.of("x", toX, "y", 1f, "t", 700f, "type", "up"));
        long now = System.currentTimeMillis();
        Map<String, Object> m = new HashMap<>();
        m.put("bgImageWidth", w);
        m.put("bgImageHeight", h);
        m.put("startTime", now - 700);
        m.put("stopTime", now);
        m.put("trackList", list);
        return m;
    }

    @Test
    void sliderVerifyOnceAndSaveSample() throws Exception {
        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("slider");
        Map<String, Object> c = svc.generate("1.2.3.4", "SLIDER");
        assertEquals(CaptchaService.SLIDER, c.get("type"));
        String id = (String) c.get("captchaId");
        float pct = sliderAnswer(id);
        Path out = Path.of("target", "captcha-sample");
        Files.createDirectories(out);
        Files.write(out.resolve("slider-bg.jpg"), Base64.getDecoder().decode(((String) c.get("backgroundImage")).replaceFirst("^data:[^,]+,", "")));
        Files.write(out.resolve("slider-piece.png"), Base64.getDecoder().decode(((String) c.get("templateImage")).replaceFirst("^data:[^,]+,", "")));

        assertTrue(svc.verify(id, slideTrack(pct * 340, 340, 204), null), "拖到缺口（按显示宽 340 算）通过");
        assertFalse(svc.verify(id, slideTrack(pct * 340, 340, 204), null), "只能用一次");

        Map<String, Object> c2 = svc.generate("1.2.3.4", "SLIDER");
        String id2 = (String) c2.get("captchaId");
        assertFalse(svc.verify(id2, slideTrack(sliderAnswer(id2) * 340 + 40, 340, 204), null), "差 40 像素不通过");
    }

    @Test
    void mathVerifyOnceAndSaveSample() throws Exception {
        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("math");
        Map<String, Object> c = svc.generate("1.2.3.4", "MATH");
        assertEquals(CaptchaService.MATH, c.get("type"));
        String id = (String) c.get("captchaId");
        String ans = store.get("captcha:tac:math:" + id);
        assertNotNull(ans);
        Path out = Path.of("target", "captcha-sample");
        Files.createDirectories(out);
        Files.write(out.resolve("math.png"), Base64.getDecoder().decode(((String) c.get("backgroundImage")).replaceFirst("^data:[^,]+,", "")));

        assertTrue(svc.verify(id, null, " " + ans + " "));
        assertFalse(svc.verify(id, null, ans), "只能用一次");

        Map<String, Object> c2 = svc.generate("1.2.3.4", "MATH");
        String id2 = (String) c2.get("captchaId");
        assertFalse(svc.verify(id2, null, String.valueOf(Integer.parseInt(store.get("captcha:tac:math:" + id2)) + 1)));
        assertFalse(store.containsKey("captcha:tac:math:" + id2), "答错也作废");

        ReflectionTestUtils.setField(svc, "minSolveMs", 1000L);
        Map<String, Object> c3 = svc.generate("1.2.3.4", "MATH");
        String id3 = (String) c3.get("captchaId");
        assertFalse(svc.verify(id3, null, store.get("captcha:tac:math:" + id3)), "领到就提交判不通过");
    }

    @Test
    void modeSwitch() {
        when(cfg.get(eq(CaptchaService.MODE_KEY), anyString())).thenReturn("off");
        assertFalse(svc.requiredForPcLogin("anyone"));
        when(cfg.get(eq(CaptchaService.MODE_KEY), anyString())).thenReturn("always");
        assertTrue(svc.requiredForPcLogin("anyone"));
        when(cfg.get(eq(CaptchaService.MODE_KEY), anyString())).thenReturn("users: 15756695123 ,TestPc");
        assertTrue(svc.requiredForPcLogin("15756695123"));
        assertTrue(svc.requiredForPcLogin("testpc"));
        assertFalse(svc.requiredForPcLogin("shiyong888888"));
        assertFalse(svc.requiredForPcLogin(null));
    }

    @Test
    void passTicketOncePerPcAndIp() {
        svc.rememberPass("TestPc", "PCDEV1", "1.2.3.4");
        assertFalse(svc.consumePass("testpc", "PCDEV2", "1.2.3.4"), "别的电脑不认");
        assertFalse(svc.consumePass("other", "PCDEV1", "1.2.3.4"), "别的账号不认");
        assertTrue(svc.consumePass("testpc", "PCDEV1", "1.2.3.4"), "同账号同电脑同 IP（不分大小写）认");
        assertFalse(svc.consumePass("testpc", "PCDEV1", "1.2.3.4"), "只能用一次");

        svc.rememberPass("testpc", "PCDEV1", "1.2.3.4");
        assertFalse(svc.consumePass("testpc", "PCDEV1", "5.6.7.8"), "换 IP 不认，且这张作废");
        assertFalse(svc.consumePass("testpc", "PCDEV1", "1.2.3.4"));
        assertFalse(svc.consumePass("testpc", null, "1.2.3.4"));
    }

    @Test
    void pcOpCaptcha() {
        com.example.aidevicecontrol.entity.User pc = new com.example.aidevicecontrol.entity.User();
        pc.setUsername("testpc");
        pc.setUserType(com.example.aidevicecontrol.enums.UserType.VIP_CONTROL);
        com.example.aidevicecontrol.entity.User phone = new com.example.aidevicecontrol.entity.User();
        phone.setUsername("testpc");
        phone.setUserType(com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW);

        when(cfg.get(eq(CaptchaService.MODE_KEY), anyString())).thenReturn("off");
        assertNull(svc.checkPcOp(pc, null, null, null), "开关关着不要");
        when(cfg.get(eq(CaptchaService.MODE_KEY), anyString())).thenReturn("always");
        assertNull(svc.checkPcOp(phone, null, null, null), "手机账号不要");
        assertEquals(1010, svc.checkPcOp(pc, null, null, null).get("code"), "没带 = 1010");
        assertEquals(1011, svc.checkPcOp(pc, "MATH_x", null, "3").get("code"), "不存在的验证码 = 1011");

        when(cfg.get(eq(CaptchaService.TYPE_KEY), anyString())).thenReturn("math");
        String id = (String) svc.generate("1.2.3.4", "MATH").get("captchaId");
        String ans = store.get("captcha:tac:math:" + id);
        assertNull(svc.checkPcOp(pc, id, null, ans), "答对通过");
        assertEquals(1011, svc.checkPcOp(pc, id, null, ans).get("code"), "同一张不能再用");
    }
}
