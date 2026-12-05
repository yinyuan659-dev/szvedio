package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.service.NetDiagService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NetDiagServiceTest {

    @TempDir
    Path root;
    NetDiagService svc;

    @BeforeEach
    void setUp() {
        svc = new NetDiagService();
        ReflectionTestUtils.setField(svc, "uploadPath", root.toString());
    }

    @Test
    void saveThenListAndDownload() throws Exception {
        Map<String, Object> saved = svc.save("系统代理 127.0.0.1:10808（无人监听）", "shiyong888888", "DESKTOP-1",
                "系统代理指向死端口", "1.0.0", "1.2.3.4");
        String date = (String) saved.get("date");
        String name = (String) saved.get("name");
        List<Map<String, Object>> list = svc.list(date);
        assertEquals(1, list.size());
        assertEquals("shiyong888888", list.get(0).get("account"));
        assertEquals("系统代理指向死端口", list.get(0).get("summary"));
        assertEquals("1.2.3.4", list.get(0).get("ip"));
        Path f = svc.resolveFile(date, name);
        assertNotNull(f);
        assertTrue(Files.readString(f).contains("10808"));
        assertEquals(List.of(date), svc.listDates());
    }

    @Test
    void rejectsEmptyAndOversized() {
        assertThrows(IllegalArgumentException.class, () -> svc.save("  ", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> svc.save("x".repeat(2 * 1024 * 1024 + 1), null, null, null, null, null));
    }

    @Test
    void noPathTraversalOrMetaDownload() throws Exception {
        Files.writeString(root.resolve("secret.txt"), "x");
        Map<String, Object> saved = svc.save("ok", null, null, null, null, null);
        String date = (String) saved.get("date");
        assertNull(svc.resolveFile("..", "secret.txt"));
        assertNull(svc.resolveFile(date, "../../secret.txt"));
        assertNull(svc.resolveFile(date, saved.get("name") + ".meta"));
        svc.delete("..", null);
        assertTrue(Files.exists(root.resolve("secret.txt")));
    }
}
