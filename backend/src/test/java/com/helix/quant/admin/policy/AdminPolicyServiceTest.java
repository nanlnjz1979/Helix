package com.helix.quant.admin.policy;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminPolicyServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-11T00:00:00Z"), ZoneOffset.UTC);

    private AdminPolicyRepository repository = mock(AdminPolicyRepository.class);
    private final AdminPolicyService service = new AdminPolicyService(repository, CLOCK);

    private Map<String, Object> backupPayload(Object rpo, Object rto, Object retention, Object team, Object contact) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rpoMinutes", rpo);
        payload.put("rtoMinutes", rto);
        payload.put("retentionDays", retention);
        payload.put("ownerTeam", team);
        payload.put("ownerContact", contact);
        return payload;
    }

    private Map<String, Object> validBackupPayload() {
        return backupPayload(60, 240, 30, "quant-ops", "ops@example.com");
    }

    @Test
    void saveNormalizesValuesThenUpdatesCurrentAndAppendsAVersion() {
        when(repository.append(eq(AdminPolicyKind.BACKUP), any(), eq("usr_admin"), eq("调低 RPO"), any()))
                .thenReturn(new AdminPolicyVersion("apv_2", "backup", 2, Map.of(), "usr_admin", "调低 RPO",
                        OffsetDateTime.now(CLOCK)));

        // 表单提交的数字可能是字符串，归一化后必须落成 int，否则版本快照的形状会飘。
        AdminPolicyVersion version = service.save(AdminPolicyKind.BACKUP,
                backupPayload("30", "240", "30", "  quant-ops  ", "ops@example.com"), "usr_admin", "调低 RPO");

        assertThat(version.versionNo()).isEqualTo(2);
        Map<String, Object> expected = backupPayload(30, 240, 30, "quant-ops", "ops@example.com");
        verify(repository).updateCurrent(eq(AdminPolicyKind.BACKUP), eq(expected), any());
        verify(repository).append(eq(AdminPolicyKind.BACKUP), eq(expected), eq("usr_admin"), eq("调低 RPO"), any());
    }

    @Test
    void saveRejectsAMissingFieldWithTheFieldName() {
        Map<String, Object> payload = validBackupPayload();
        payload.remove("retentionDays");

        assertThatThrownBy(() -> service.save(AdminPolicyKind.BACKUP, payload, "usr_admin", null))
                .isInstanceOf(AdminPolicyValidationException.class)
                .hasMessageContaining("retentionDays");
        verifyNoInteractions(repository);
    }

    @Test
    void saveRejectsNonPositiveAndNonNumericValues() {
        assertThatThrownBy(() -> service.save(AdminPolicyKind.BACKUP,
                backupPayload(0, 240, 30, "quant-ops", null), "usr_admin", null))
                .isInstanceOf(AdminPolicyValidationException.class)
                .hasMessageContaining("必须大于 0");

        assertThatThrownBy(() -> service.save(AdminPolicyKind.BACKUP,
                backupPayload("abc", 240, 30, "quant-ops", null), "usr_admin", null))
                .isInstanceOf(AdminPolicyValidationException.class)
                .hasMessageContaining("必须是整数");
    }

    @Test
    void saveRequiresOwnerTeamButAllowsEmptyContact() {
        assertThatThrownBy(() -> service.save(AdminPolicyKind.BACKUP,
                backupPayload(60, 240, 30, "   ", "ops@example.com"), "usr_admin", null))
                .isInstanceOf(AdminPolicyValidationException.class)
                .hasMessageContaining("负责人团队");

        when(repository.append(any(), any(), any(), any(), any()))
                .thenReturn(new AdminPolicyVersion("apv_2", "backup", 2, Map.of(), "usr_admin", null,
                        OffsetDateTime.now(CLOCK)));
        service.save(AdminPolicyKind.BACKUP, backupPayload(60, 240, 30, "quant-ops", "  "), "usr_admin", null);

        // 空联系方式归一化成 null，而不是空串。
        verify(repository).updateCurrent(eq(AdminPolicyKind.BACKUP),
                eq(backupPayload(60, 240, 30, "quant-ops", null)), any());
    }

    @Test
    void saveRejectsAnOverlongOwnerTeam() {
        assertThatThrownBy(() -> service.save(AdminPolicyKind.BACKUP,
                backupPayload(60, 240, 30, "x".repeat(121), null), "usr_admin", null))
                .isInstanceOf(AdminPolicyValidationException.class)
                .hasMessageContaining("120");
    }

    @Test
    void applyVersionReappliesHistoricalValuesAsANewVersion() {
        Map<String, Object> historical = backupPayload(120, 480, 90, "platform-ops", "platform-ops@helix.local");
        when(repository.findVersion(AdminPolicyKind.BACKUP, "apv_1"))
                .thenReturn(Optional.of(new AdminPolicyVersion("apv_1", "backup", 1, historical, null,
                        "初始化", OffsetDateTime.now(CLOCK))));
        when(repository.append(any(), any(), any(), any(), any()))
                .thenReturn(new AdminPolicyVersion("apv_3", "backup", 3, historical, "usr_admin", null,
                        OffsetDateTime.now(CLOCK)));

        service.applyVersion(AdminPolicyKind.BACKUP, "apv_1", "usr_admin", null);

        verify(repository).updateCurrent(eq(AdminPolicyKind.BACKUP), eq(historical), any());
        // 未填原因时自动记成「回滚到 v1」，否则历史里看不出这是一次回滚。
        verify(repository).append(eq(AdminPolicyKind.BACKUP), eq(historical), eq("usr_admin"), eq("回滚到 v1"), any());
    }

    @Test
    void applyVersionRejectsAnUnknownVersion() {
        when(repository.findVersion(AdminPolicyKind.BACKUP, "missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.applyVersion(AdminPolicyKind.BACKUP, "missing", "usr_admin", null))
                .isInstanceOf(AdminPolicyNotFoundException.class);
        verify(repository, never()).updateCurrent(any(), any(), any());
    }

    @Test
    void lifecycleValidationOnlyRequiresItsOwnFields() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("resultRetentionDays", 90);
        payload.put("logRetentionDays", 14);
        payload.put("reportRetentionDays", 30);
        payload.put("tempRetentionHours", 48);
        payload.put("ownerTeam", "quant-ops");
        when(repository.append(any(), any(), any(), any(), any()))
                .thenReturn(new AdminPolicyVersion("apv_2", "lifecycle", 2, payload, "usr_admin", null,
                        OffsetDateTime.now(CLOCK)));

        service.save(AdminPolicyKind.LIFECYCLE, payload, "usr_admin", null);

        // 生命周期没有 rpoMinutes，不该因为「缺 rpoMinutes」报错。
        verify(repository).updateCurrent(eq(AdminPolicyKind.LIFECYCLE), any(), any());
    }

    @Test
    void getReturnsCurrentValuesAndHistory() {
        when(repository.loadCurrent(AdminPolicyKind.BACKUP)).thenReturn(validBackupPayload());
        when(repository.history(AdminPolicyKind.BACKUP)).thenReturn(List.of());

        AdminPolicySnapshot snapshot = service.get(AdminPolicyKind.BACKUP);

        assertThat(snapshot.current()).isEqualTo(validBackupPayload());
        assertThat(snapshot.history()).isEmpty();
    }
}
