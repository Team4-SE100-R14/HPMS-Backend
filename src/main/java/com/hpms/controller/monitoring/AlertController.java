package com.hpms.controller.monitoring;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.monitoring.MedicalAlertResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.monitoring.MedicalAlertService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * The live alert desk of the wards (UC-REC-05.3.*). The wards of a caller come from the {@code khoaPhongIds} claim of
 * their token, never from the URL. Nurses and doctors only; responses carry clinical data and are never cached.
 *
 * <p>The stream accepts the Bearer header (a fetch-based SSE client) or a one-time {@code ?ticket=} from
 * {@code POST /api/v1/auth/stream-tickets} (the browser's {@code EventSource} cannot send the Bearer header). It ends
 * when the token expires; the client refreshes the token and reconnects, with {@code Last-Event-ID} when it can.
 */
@RestController
@RequestMapping("/api/v1/monitoring/alerts")
@PreAuthorize(MonitoringConstants.BEDSIDE_STAFF)
public class AlertController {

    private final AlertStreamHub alertStreamHub;
    private final MedicalAlertService alertService;

    public AlertController(AlertStreamHub alertStreamHub, MedicalAlertService alertService) {
        this.alertStreamHub = alertStreamHub;
        this.alertService = alertService;
    }

    /** Opens the stream of every ward in the token; with {@code Last-Event-ID} the missed alerts are replayed first. */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = MonitoringConstants.LAST_EVENT_ID_HEADER, required = false) String lastEventId) {
        // 1. The wards to listen to come from the token, never from the URL.
        List<String> wards = wardsOf(jwt);
        if (wards.isEmpty()) {
            // a stream with nothing to deliver would look healthy and stay silent: say so instead
            throw new AppException(SystemErrorCode.FORBIDDEN);
        }
        // 2. Register the connection. The hub replays what the client missed (when it sent Last-Event-ID), then keeps
        //    the connection open and pushes new events. The session id and the token expiry let the hub close the
        //    stream when the user logs out or the token runs out.
        SseEmitter emitter = alertStreamHub.subscribe(
                jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID), wards, jwt.getExpiresAt(),
                parseEventId(lastEventId));
        // 3. "no-store" and X-Accel-Buffering keep browsers, caches and Nginx from holding the events back.
        return NoStoreResponses.of(ResponseEntity.ok().header("X-Accel-Buffering", "no"))
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(emitter);
    }

    @GetMapping("/unacknowledged")
    public ResponseEntity<BaseResponse<List<MedicalAlertResponse>>> unacknowledged(@AuthenticationPrincipal Jwt jwt) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(alertService.unacknowledged(wardsOf(jwt))));
    }

    @PostMapping("/{alertId}/acknowledge")
    public ResponseEntity<BaseResponse<MedicalAlertResponse>> acknowledge(@AuthenticationPrincipal Jwt jwt,
                                                                          @PathVariable String alertId) {
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok(alertService.acknowledge(alertId, jwt.getSubject(), wardsOf(jwt))));
    }

    private static List<String> wardsOf(Jwt jwt) {
        List<String> wards = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        return wards == null ? List.of() : wards;
    }

    /** The id of the last frame the client saw; anything that is not a number is treated as no id. */
    private static Long parseEventId(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(header.strip());
            return id >= 0 ? id : null;
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
