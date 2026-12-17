package com.hpms.service.analytics.impl;

import com.hpms.dto.response.analytics.AiReportDetailResponse;
import com.hpms.dto.response.analytics.AiReportDownloadResponse;
import com.hpms.entity.analytics.MonthlyAiReport;
import com.hpms.exception.AppException;
import com.hpms.repository.analytics.MonthlyAiReportRepository;
import com.hpms.service.analytics.AiReportStorageProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiReportQueryServiceImplTest {

    private final MonthlyAiReportRepository repository = mock(MonthlyAiReportRepository.class);
    private final S3Presigner presigner = mock(S3Presigner.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<S3Presigner> provider = mock(ObjectProvider.class);

    private final AiReportStorageProperties storage =
            new AiReportStorageProperties("hpms-prod-datalake-gold-1", "ap-southeast-2", Duration.ofMinutes(15));

    private final AiReportQueryServiceImpl service =
            new AiReportQueryServiceImpl(repository, storage, provider);

    @Test
    @DisplayName("The latest run of a month is returned and an invalid month is a 400")
    void findsLatestByMonth() {
        when(repository.findFirstByReportMonthOrderByGeneratedAtDesc("2026-11"))
                .thenReturn(Optional.of(report("air_1", "reports/x.json")));

        AiReportDetailResponse response = service.findByMonth("2026-11");

        assertThat(response.reportId()).isEqualTo("air_1");
        assertThat(response.downloadable()).isTrue();
        assertThatThrownBy(() -> service.findByMonth("November"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
    }

    @Test
    @DisplayName("A month without a run and an unknown id are both a 404")
    void rejectsMissingRun() {
        when(repository.findFirstByReportMonthOrderByGeneratedAtDesc("2026-10")).thenReturn(Optional.empty());
        when(repository.findById("air_missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findByMonth("2026-10"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_012"));
        assertThatThrownBy(() -> service.findById("air_missing"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_012"));
    }

    @Test
    @DisplayName("A run without an S3 key cannot be downloaded")
    void refusesDownloadWithoutKey() {
        when(repository.findById("air_1")).thenReturn(Optional.of(report("air_1", null)));

        assertThatThrownBy(() -> service.download("air_1"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_023"));
    }

    @Test
    @DisplayName("A verified run yields a fresh presigned URL")
    void signsDownload() throws Exception {
        when(repository.findById("air_1")).thenReturn(Optional.of(report("air_1", "reports/x.json")));
        when(provider.getIfAvailable()).thenReturn(presigner);
        PresignedGetObjectRequest signed = mock(PresignedGetObjectRequest.class);
        when(signed.url()).thenReturn(URI.create("https://gold.example/reports/x.json?signature=abc").toURL());
        when(presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(signed);

        AiReportDownloadResponse response = service.download("air_1");

        assertThat(response.url()).contains("signature=abc");
        assertThat(response.expiresInSeconds()).isEqualTo(900);
    }

    private static MonthlyAiReport report(String id, String key) {
        return MonthlyAiReport.builder()
                .reportId(id)
                .reportMonth("2026-11")
                .factCheckStatus("VERIFIED")
                .reportS3Key(key)
                .generatedAt(Instant.parse("2026-12-08T01:00:00Z"))
                .build();
    }
}
