package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface PrivacyExportRepository {
    PrivacyExport save(PrivacyExport export);
    Optional<PrivacyExport> consumeForDownload(String userId, String exportId, OffsetDateTime now);
}
