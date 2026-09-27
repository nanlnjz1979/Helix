package com.helix.quant.auth;

import org.springframework.stereotype.Component;

@Component
public class JdbcPrivacyExportDataSource implements PrivacyExportDataSource {
    private final UserRepository users;
    private final MfaService mfa;
    private final SessionService sessions;
    private final DeviceService devices;

    public JdbcPrivacyExportDataSource(UserRepository users, MfaService mfa,
                                       SessionService sessions, DeviceService devices) {
        this.users = users;
        this.mfa = mfa;
        this.sessions = sessions;
        this.devices = devices;
    }

    @Override
    public PrivacyExportData load(String userId, String currentSessionId) {
        UserRecord user = users.findById(userId)
                .orElseThrow(() -> new AuthenticationFailureException("账号不存在"));
        return new PrivacyExportData(user, mfa.status(userId),
                sessions.list(userId, currentSessionId), devices.list(userId));
    }
}
