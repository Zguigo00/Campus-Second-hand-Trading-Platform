package com.campus.trading.domain.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private boolean emailVerifyEnabled = false;
    private BootstrapAdmin bootstrapAdmin = new BootstrapAdmin();

    public boolean isEmailVerifyEnabled() {
        return emailVerifyEnabled;
    }

    public void setEmailVerifyEnabled(boolean emailVerifyEnabled) {
        this.emailVerifyEnabled = emailVerifyEnabled;
    }

    public BootstrapAdmin getBootstrapAdmin() {
        return bootstrapAdmin;
    }

    public void setBootstrapAdmin(BootstrapAdmin bootstrapAdmin) {
        this.bootstrapAdmin = bootstrapAdmin;
    }

    public static class BootstrapAdmin {
        private String studentNo = "";
        private String email = "";
        private String password = "";
        private String nickname = "学院管理员";

        public String getStudentNo() { return studentNo; }
        public void setStudentNo(String studentNo) { this.studentNo = studentNo; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getNickname() { return nickname; }
        public void setNickname(String nickname) { this.nickname = nickname; }
    }
}
