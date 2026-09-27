package com.helix.quant.category;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryPolicyPublishServiceTest {
    @Test
    void publishesPolicyVersionForCategory() {
        CategoryPolicyPublishRepository repository = mock(CategoryPolicyPublishRepository.class);
        CategoryPolicyPublication publication = publication(false);
        when(repository.findByIdempotency("cat_research", "pol_v2", "publish-1"))
                .thenReturn(Optional.empty());
        when(repository.publish("usr_admin", "cat_research", "pol_v2", "publish-1", "升级权益"))
                .thenReturn(publication);

        CategoryPolicyPublication result = new CategoryPolicyPublishService(repository)
                .publish("usr_admin", "cat_research", new CategoryPolicyPublishRequest("pol_v2", "publish-1", "升级权益"));

        assertEquals("pol_v2", result.policyVersionId());
        assertEquals("active", result.categoryStatus());
        verify(repository).publish("usr_admin", "cat_research", "pol_v2", "publish-1", "升级权益");
    }

    @Test
    void returnsExistingPublicationForRepeatedIdempotencyKey() {
        CategoryPolicyPublishRepository repository = mock(CategoryPolicyPublishRepository.class);
        CategoryPolicyPublication existing = publication(false);
        when(repository.findByIdempotency("cat_research", "pol_v2", "publish-1"))
                .thenReturn(Optional.of(existing));

        CategoryPolicyPublication result = new CategoryPolicyPublishService(repository)
                .publish("usr_admin", "cat_research", new CategoryPolicyPublishRequest("pol_v2", "publish-1", "升级权益"));

        assertEquals(true, result.replayed());
    }

    @Test
    void rejectsBlankIdempotencyAndReason() {
        CategoryPolicyPublishRepository repository = mock(CategoryPolicyPublishRepository.class);
        CategoryPolicyPublishService service = new CategoryPolicyPublishService(repository);

        assertThrows(IllegalArgumentException.class, () -> service.publish("usr_admin", "cat_research",
                new CategoryPolicyPublishRequest("pol_v2", " ", "升级权益")));
        assertThrows(IllegalArgumentException.class, () -> service.publish("usr_admin", "cat_research",
                new CategoryPolicyPublishRequest("pol_v2", "publish-1", " ")));
    }

    private static CategoryPolicyPublication publication(boolean replayed) {
        return new CategoryPolicyPublication("pub_1", "cat_research", "pol_v2", "pol_v1",
                "usr_admin", "publish-1", "升级权益", "active",
                OffsetDateTime.parse("2026-08-14T12:00:00Z"), replayed);
    }
}
