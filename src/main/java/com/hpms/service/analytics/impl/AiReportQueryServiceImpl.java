package com.hpms.service.analytics.impl;

import com.hpms.dto.response.analytics.AiReportDetailResponse;
import com.hpms.dto.response.analytics.AiReportDownloadResponse;
import com.hpms.entity.analytics.MonthlyAiReport;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.analytics.MonthlyAiReportRepository;
import com.hpms.service.analytics.AiReportQueryService;
import com.hpms.service.analytics.AiReportStorageProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

/** Reads the recorded monthly AI reports and issues short-lived download links. */
@Service
public class AiReportQueryServiceImpl implements AiReportQueryService {

    private static final Duration DEFAULT_URL_TTL = Duration.ofMinutes(15);

    private final MonthlyAiReportRepository repository;
    private final AiReportStorageProperties storage;
    private final ObjectProvider<S3Presigner> presignerProvider;

    public AiReportQueryServiceImpl(MonthlyAiReportRepository repository,
                                    AiReportStorageProperties storage,
                                    ObjectProvider<S3Presigner> presignerProvider) {
        this.repository = repository;
        this.storage = storage;
        this.presignerProvider = presignerProvider;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public AiReportDetailResponse findByMonth(String month) {
        YearMonth period = parseMonth(month);
        MonthlyAiReport report = repository.findFirstByReportMonthOrderByGeneratedAtDesc(period.toString())
                .orElseThrow(() -> new AppException(ReportErrorCode.REPORT_UNKNOWN));
        return toResponse(report);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public AiReportDetailResponse findById(String reportId) {
        return toResponse(requireReport(reportId));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public AiReportDownloadResponse download(String reportId) {
        MonthlyAiReport report = requireReport(reportId);
        String bucket = storage == null ? null : storage.bucket();
        if (report.getReportS3Key() == null || report.getReportS3Key().isBlank()
                || bucket == null || bucket.isBlank()) {
            throw new AppException(ReportErrorCode.AI_REPORT_DOWNLOAD_UNAVAILABLE);
        }
        S3Presigner presigner = presignerProvider.getIfAvailable();
        if (presigner == null) {
            throw new AppException(ReportErrorCode.AI_REPORT_DOWNLOAD_UNAVAILABLE);
        }

        Duration ttl = storage.presignedUrlTtl();
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            ttl = DEFAULT_URL_TTL;
        }
        GetObjectRequest getObject = GetObjectRequest.builder()
                .bucket(bucket)
                .key(report.getReportS3Key())
                .build();
        String url = presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .getObjectRequest(getObject)
                        .build())
                .url()
                .toString();
        return new AiReportDownloadResponse(url, ttl.toSeconds());
    }

    private MonthlyAiReport requireReport(String reportId) {
        return repository.findById(reportId)
                .orElseThrow(() -> new AppException(ReportErrorCode.REPORT_UNKNOWN));
    }

    private static YearMonth parseMonth(String month) {
        try {
            return YearMonth.parse(month == null ? "" : month.strip());
        } catch (DateTimeParseException malformed) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
    }

    private static AiReportDetailResponse toResponse(MonthlyAiReport report) {
        boolean downloadable = report.getReportS3Key() != null && !report.getReportS3Key().isBlank();
        return new AiReportDetailResponse(
                report.getReportId(),
                report.getReportMonth(),
                report.getComparisonPeriod(),
                report.getFactCheckStatus(),
                report.getAiInsightSummary(),
                report.getAiInsightFull(),
                report.getReportS3Key(),
                report.getPipelineExecutionArn(),
                report.getGeneratedAt(),
                report.getEmailDispatchedAt(),
                report.getZaloDispatchedAt(),
                downloadable);
    }
}
