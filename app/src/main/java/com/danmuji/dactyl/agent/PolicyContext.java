package com.danmuji.dactyl.agent;

/**
 * {@link Policy}가 판정할 때 보는 화면·설정 상태 — 순수 자바.
 */
public final class PolicyContext {

    public final String foregroundPackage;
    public final String screenText;
    public final boolean passwordFieldPresent;
    public final boolean sensitiveViewPresent;
    public final boolean otpDetected;
    public final boolean keyguardLocked;
    public final boolean externalTextSeen;
    public final boolean confirmDelete;
    public final boolean confirmSend;
    public final boolean confirmChange;

    private PolicyContext(Builder b) {
        this.foregroundPackage = b.foregroundPackage;
        this.screenText = b.screenText;
        this.passwordFieldPresent = b.passwordFieldPresent;
        this.sensitiveViewPresent = b.sensitiveViewPresent;
        this.otpDetected = b.otpDetected;
        this.keyguardLocked = b.keyguardLocked;
        this.externalTextSeen = b.externalTextSeen;
        this.confirmDelete = b.confirmDelete;
        this.confirmSend = b.confirmSend;
        this.confirmChange = b.confirmChange;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 기본값: 확인 토글 모두 켜짐, 나머지 false. */
    public static final class Builder {
        private String foregroundPackage = "";
        private String screenText = "";
        private boolean passwordFieldPresent;
        private boolean sensitiveViewPresent;
        private boolean otpDetected;
        private boolean keyguardLocked;
        private boolean externalTextSeen;
        private boolean confirmDelete = true;
        private boolean confirmSend = true;
        private boolean confirmChange = true;

        public Builder foregroundPackage(String v) {
            this.foregroundPackage = v == null ? "" : v;
            return this;
        }

        public Builder screenText(String v) {
            this.screenText = v == null ? "" : v;
            return this;
        }

        public Builder passwordFieldPresent(boolean v) {
            this.passwordFieldPresent = v;
            return this;
        }

        public Builder sensitiveViewPresent(boolean v) {
            this.sensitiveViewPresent = v;
            return this;
        }

        public Builder otpDetected(boolean v) {
            this.otpDetected = v;
            return this;
        }

        public Builder keyguardLocked(boolean v) {
            this.keyguardLocked = v;
            return this;
        }

        public Builder externalTextSeen(boolean v) {
            this.externalTextSeen = v;
            return this;
        }

        public Builder confirmDelete(boolean v) {
            this.confirmDelete = v;
            return this;
        }

        public Builder confirmSend(boolean v) {
            this.confirmSend = v;
            return this;
        }

        public Builder confirmChange(boolean v) {
            this.confirmChange = v;
            return this;
        }

        public PolicyContext build() {
            return new PolicyContext(this);
        }
    }
}
