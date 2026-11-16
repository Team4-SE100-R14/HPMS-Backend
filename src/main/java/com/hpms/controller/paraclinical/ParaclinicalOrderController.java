package com.hpms.controller.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;
import com.hpms.service.paraclinical.ParaclinicalOrderService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The doctor's side of paraclinical work (UC-CLS-01): the service catalog, the order of an encounter and its results.
 * Doctors only; which encounter a doctor may act on is decided by the service. A doctor cannot change a result: there
 * is no route for it, results are entered by technicians ({@link ParaclinicalWorkController}).
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(ParaclinicalConstants.DOCTOR_ONLY)
public class ParaclinicalOrderController {

    private final ParaclinicalOrderService orderService;

    public ParaclinicalOrderController(ParaclinicalOrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping("/paraclinical/services")
    public ResponseEntity<BaseResponse<List<ParaclinicalServiceResponse>>> listServices() {
        return ResponseEntity.ok(BaseResponse.ok("Danh mục dịch vụ cận lâm sàng", orderService.listServices()));
    }

    @PostMapping("/encounters/{encounterId}/paraclinical-order")
    public ResponseEntity<BaseResponse<ParaclinicalOrderResponse>> create(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @Valid @RequestBody CreateParaclinicalOrderRequest request) {
        ParaclinicalOrderResponse created = orderService.create(encounterId, request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.status(201))
                .body(BaseResponse.created("Đã gửi phiếu chỉ định cận lâm sàng", created));
    }

    @GetMapping("/encounters/{encounterId}/paraclinical-order")
    public ResponseEntity<BaseResponse<ParaclinicalOrderResponse>> get(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId) {
        ParaclinicalOrderResponse order = orderService.get(encounterId, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Phiếu chỉ định cận lâm sàng", order));
    }
}
