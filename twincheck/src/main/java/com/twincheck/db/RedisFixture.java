package com.twincheck.db;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import redis.clients.jedis.Jedis;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

/** One isolated Redis container shared by both application versions during state-compatibility tests. */
public final class RedisFixture implements AutoCloseable {
    private static final String SENTINEL_KEY = "__twincheck:redis:instance";

    private final GenericContainer<?> container;
    private final String instanceId;
    private boolean started;

    public RedisFixture(String image) {
        this.container = new GenericContainer<>(DockerImageName.parse(image))
                .withExposedPorts(6379)
                .withStartupTimeout(Duration.ofSeconds(60));
        this.instanceId = UUID.randomUUID().toString();
    }

    public void start() {
        container.start();
        started = true;
        try (Jedis jedis = jedis()) {
            jedis.set(SENTINEL_KEY, instanceId);
        }
    }

    public String host() {
        ensureStarted();
        return container.getHost();
    }

    public int port() {
        ensureStarted();
        return container.getMappedPort(6379);
    }

    public String uri() {
        return "redis://" + host() + ":" + port();
    }

    public Jedis jedis() {
        ensureStarted();
        return new Jedis(host(), port());
    }

    /** Verifies this is the active TwinCheck-managed container before destructive cleanup. */
    public void verifyTarget() {
        ensureStarted();
        if (!container.isRunning()) {
            throw new IllegalStateException("Redis cleanup refused: container is not running");
        }
        String expectedHost = container.getHost();
        Integer expectedPort = container.getMappedPort(6379);
        if (expectedHost == null || expectedPort == null || expectedPort <= 0) {
            throw new IllegalStateException("Redis cleanup refused: container endpoint is unavailable");
        }
        try (Jedis jedis = new Jedis(expectedHost, expectedPort)) {
            String actual = jedis.get(SENTINEL_KEY);
            if (!instanceId.equals(actual)) {
                throw new IllegalStateException("Redis cleanup refused: sentinel mismatch for "
                        + expectedHost + ":" + expectedPort + " (expected active TwinCheck instance)");
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Redis cleanup refused: could not verify active Testcontainers target: "
                    + e.getMessage(), e);
        }
    }

    public void reset() {
        verifyTarget();
        try (Jedis jedis = jedis()) {
            jedis.flushAll();
            jedis.set(SENTINEL_KEY, instanceId);
        }
    }

    public String instanceId() {
        return instanceId;
    }

    public boolean isStarted() {
        return started && container.isRunning();
    }

    private void ensureStarted() {
        if (!started) {
            throw new IllegalStateException("Redis fixture not started");
        }
    }

    @Override
    public void close() {
        if (started) {
            container.stop();
            started = false;
        }
    }
}
