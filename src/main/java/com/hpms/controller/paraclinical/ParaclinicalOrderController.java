package com.hpms.controller.paraclinical;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.ParaclinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.common.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalEventStream;
import com.hpms.service.paraclinical.ParaclinicalOrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The doctor's side of paraclinical work (UC-CLS-01): the service catalog, the orders of an encounter, their results,
 * and the confirmation that the results were read. Doctors only; which encounter a doctor may act on is decided by the
 * service. A doctor reads results and is told when they are in; results are entered by technicians
 * ({@link ParaclinicalWorkController}).
 *
 * <p>An encounter can have several orders, one after the other, so they form a collection under the encounter:
 * {@code /encounters/{encounterId}/paraclinical-orders/{orderId}}, like the addenda of issue 18.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(ParaclinicalConstants.DOCTOR_ONLY)
public class ParaclinicalOrderController {

    /** What a client may use as an idempotency key: a UUID, or any token of 1 to 64 safe characters. */
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,64}");
    private static final String ORDERS = "/encounters/{encounterId}/paraclinical-orders";

    private final ParaclinicalOrderService orderService;
    private final ParaclinicalEventStream eventStream;

    public ParaclinicalOrderController(ParaclinicalOrderService orderService, ParaclinicalEventStream eventStream) {
        this.orderService = orderService;
        this.eventStream = eventStream;
    }

    @GetMapping("/paraclinical/services")
    public ResponseEntity<BaseResponse<List<ParaclinicalServiceResponse>>> listServices() {
        return ResponseEntity.ok(BaseResponse.ok("Danh mục dịch vụ cận lâm sàng", orderService.listServices()));
    }

    @PostMapping(ORDERS)
    public ResponseEntity<BaseResponse<ParaclinicalOrderResponse>> create(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateParaclinicalOrderRequest request) {
        Idempotent<ParaclinicalOrderResponse> created =
                orderService.create(encounterId, request, validKey(idempotencyKey), jwt.getSubject());
        return IdempotentResponses.of(created.replayed(), HttpStatus.CREATED).body(created.replayed()
                ? BaseResponse.ok("Phiếu chỉ định cận lâm sàng đã được gửi trước đó", created.body())
                : BaseResponse.created("Đã gửi phiếu chỉ định cận lâm sàng", created.body()));
    }

    @GetMapping(ORDERS)
    public ResponseEntity<BaseResponse<List<ParaclinicalOrderResponse>>> list(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId) {
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Các phiếu chỉ định cận lâm sàng", orderService.list(encounterId, jwt.getSubject())));
    }

    @GetMapping(ORDERS + "/{orderId}")
    public ResponseEntity<BaseResponse<ParaclinicalOrderResponse>> get(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId, @PathVariable String orderId) {
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Phiếu chỉ định cận lâm sàng", orderService.get(encounterId, orderId, jwt.getSubject())));
    }

    @PostMapping(ORDERS + "/{orderId}/acknowledge")
    public ResponseEntity<BaseResponse<ParaclinicalOrderResponse>> acknowledge(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId, @PathVariable String orderId) {
        Idempotent<ParaclinicalOrderResponse> acknowledged =
                orderService.acknowledge(encounterId, orderId, jwt.getSubject());
        return IdempotentResponses.of(acknowledged.replayed(), HttpStatus.OK)
                .body(BaseResponse.ok("Đã xác nhận đã xem kết quả cận lâm sàng", acknowledged.body()));
    }

    /**
     * Server-sent events for the signed-in doctor: one {@code paraclinical-order-completed} event whenever an order of
     * theirs has all its results. Authenticate with the Bearer header (a fetch-based client) or, for the browser's
     * {@code EventSource}, which cannot send it, with a one-time {@code ?ticket=} from
     * {@code POST /api/v1/auth/stream-tickets}.
     */
    @GetMapping(value = "/paraclinical/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(@AuthenticationPrincipal Jwt jwt) {
        return NoStoreResponses.of(ResponseEntity.ok().header("X-Accel-Buffering", "no"))
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(eventStream.subscribe(
                        jwt.getSubject(),
                        jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID),
                        jwt.getExpiresAt()));
    }

    private static String validKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return null;
        }
        String key = idempotencyKey.strip();
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Idempotency-Key phải gồm 1 đến 64 ký tự chữ, số, '.', '_', ':' hoặc '-'");
        }
        return key;
    }
}
