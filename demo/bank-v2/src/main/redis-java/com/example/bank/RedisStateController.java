package com.example.bank;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpSession;
import java.io.*;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/redis")
@Profile("redis")
public class RedisStateController {
    private final StringRedisTemplate redis;

    @Value("${twincheck.redis.regression:none}")
    private String regression;

    public RedisStateController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @PostMapping("/session")
    public Map<String, Object> writeSession(@RequestBody(required = false) Map<String, Object> body, HttpSession session) {
        String value = body == null ? "session-value" : String.valueOf(body.getOrDefault("value", "session-value"));
        session.setAttribute("user", value);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "ok");
        out.put("sessionId", session.getId());
        out.put("user", value);
        return out;
    }

    @GetMapping("/session")
    public ResponseEntity<Map<String, Object>> readSession(HttpSession session) {
        Object user = session.getAttribute("user");
        Map<String, Object> out = new LinkedHashMap<>();
        if (user == null) {
            out.put("status", "missing");
            return ResponseEntity.status(404).body(out);
        }
        out.put("status", "ok");
        out.put("sessionId", session.getId());
        out.put("user", String.valueOf(user));
        return ResponseEntity.ok(out);
    }

    @PostMapping("/cache/{key}")
    public Map<String, Object> writeCache(@PathVariable String key, @RequestBody(required = false) Map<String, Object> body) {
        String value = body == null ? "cached-value" : String.valueOf(body.getOrDefault("value", "cached-value"));
        long ttlSeconds = body != null && body.get("ttlSeconds") instanceof Number n ? n.longValue() : 300L;
        redis.opsForValue().set("cache:" + key, value, Duration.ofSeconds(ttlSeconds));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "ok");
        out.put("key", "cache:" + key);
        out.put("value", value);
        out.put("ttlSeconds", ttlSeconds);
        return out;
    }

    @GetMapping("/cache/{key}")
    public ResponseEntity<Map<String, Object>> readCache(@PathVariable String key) {
        String redisKey = "cache:" + key;
        String value = redis.opsForValue().get(redisKey);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", redisKey);
        if (value == null) {
            out.put("status", "missing");
            return ResponseEntity.status(404).body(out);
        }
        Long ttl = redis.getExpire(redisKey);
        out.put("status", "ok");
        out.put("value", value);
        out.put("ttlSeconds", ttl);
        return ResponseEntity.ok(out);
    }

    @PostMapping("/object/{key}")
    public Map<String, Object> writeObject(@PathVariable String key, @RequestBody(required = false) Map<String, Object> body) throws Exception {
        String id = body == null ? key : String.valueOf(body.getOrDefault("id", key));
        String value = body == null ? "payload" : String.valueOf(body.getOrDefault("value", "payload"));
        String redisKey = "obj:" + key;
        byte[] bytes = serializePayload(id, value);
        redis.opsForValue().set(redisKey, Base64.getEncoder().encodeToString(bytes), Duration.ofSeconds(600));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "ok");
        out.put("key", redisKey);
        out.put("id", id);
        out.put("value", value);
        out.put("format", formatName());
        return out;
    }

    @GetMapping("/object/{key}")
    public ResponseEntity<Map<String, Object>> readObject(@PathVariable String key) {
        String redisKey = "obj:" + key;
        String encoded = redis.opsForValue().get(redisKey);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", redisKey);
        if (encoded == null) {
            out.put("status", "missing");
            return ResponseEntity.status(404).body(out);
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            Map<String, Object> payload = deserializePayload(bytes);
            out.put("status", "ok");
            out.putAll(payload);
            return ResponseEntity.ok(out);
        } catch (Exception e) {
            out.put("status", "error");
            out.put("error", e.getClass().getSimpleName());
            out.put("message", String.valueOf(e.getMessage()));
            return ResponseEntity.status(500).body(out);
        }
    }

    private String formatName() {
        if ("bidirectional".equalsIgnoreCase(regression)) return "v2-bidirectional";
        if ("directional".equalsIgnoreCase(regression)) return "v2-directional";
        return "v2";
    }

    private byte[] serializePayload(String id, String value) throws Exception {
        if ("bidirectional".equalsIgnoreCase(regression)) {
            return javaSerialize(new PayloadV2(id, value, "v2-only"));
        }
        if ("directional".equalsIgnoreCase(regression)) {
            return javaSerialize(new PayloadV2(id, value, "v2-directional"));
        }
        return javaSerialize(new PayloadV1(id, value));
    }

    private Map<String, Object> deserializePayload(byte[] bytes) throws Exception {
        Object obj;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            obj = in.readObject();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (obj instanceof PayloadV1 p) {
            if ("bidirectional".equalsIgnoreCase(regression)) {
                throw new IllegalStateException("Bidirectional regression: v2 cannot read v1 payload format");
            }
            out.put("id", p.id);
            out.put("value", p.value);
            out.put("format", "v1");
            return out;
        }
        if (obj instanceof PayloadV2 p) {
            out.put("id", p.id);
            out.put("value", p.value);
            out.put("extra", p.extra);
            out.put("format", "v2");
            return out;
        }
        throw new IllegalStateException("Unknown payload type: " + obj.getClass().getName());
    }

    private static byte[] javaSerialize(Serializable obj) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bos)) {
            out.writeObject(obj);
        }
        return bos.toByteArray();
    }

    static class PayloadV1 implements Serializable {
        private static final long serialVersionUID = 1L;
        String id;
        String value;
        PayloadV1(String id, String value) { this.id = id; this.value = value; }
    }

    static class PayloadV2 implements Serializable {
        private static final long serialVersionUID = 2L;
        String id;
        String value;
        String extra;
        PayloadV2(String id, String value, String extra) { this.id = id; this.value = value; this.extra = extra; }
    }
}
