package com.campus.trading.common.redis;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.redis")
public class DualRedisProperties {

    private Endpoint cache = new Endpoint("localhost", 6379, "", 0, 3000L);
    private Endpoint state = new Endpoint("localhost", 6380, "", 0, 3000L);

    public Endpoint getCache() {
        return cache;
    }

    public void setCache(Endpoint cache) {
        this.cache = cache;
    }

    public Endpoint getState() {
        return state;
    }

    public void setState(Endpoint state) {
        this.state = state;
    }

    public static class Endpoint {
        private String host = "localhost";
        private int port = 6379;
        private String password = "";
        private int database = 0;
        private long timeoutMs = 3000L;

        public Endpoint() {
        }

        public Endpoint(String host, int port, String password, int database, long timeoutMs) {
            this.host = host;
            this.port = port;
            this.password = password;
            this.database = database;
            this.timeoutMs = timeoutMs;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getDatabase() {
            return database;
        }

        public void setDatabase(int database) {
            this.database = database;
        }

        public long getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(long timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }
}
