package com.hpms.dto.request.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The doctor's order for paraclinical services during an encounter (REQ-PARAC-01).
 *
 * @param provisionalDiagnosis why the tests are ordered, 3 to 500 characters
 * @param serviceCodes         codes from the service catalog; at least one, a repeated code counts once
 */
public record CreateParaclinicalOrderRequest(
        @NotBlank(message = "Bắt buộc phải nhập chẩn đoán sơ bộ để chỉ định cận lâm sàng")
        @Size(min = ParaclinicalConstants.PROVISIONAL_DIAGNOSIS_MIN, max = ParaclinicalConstants.PROVISIONAL_DIAGNOSIS_MAX,
                message = "Chẩn đoán sơ bộ phải dài từ 3 đến 500 ký tự")
        String provisionalDiagnosis,

        @NotEmpty(message = "Phải chọn ít nhất một dịch vụ cận lâm sàng")
        @Size(max = ParaclinicalConstants.MAX_SERVICES_PER_ORDER, message = "Một phiếu chỉ định có tối đa 30 dịch vụ")
        List<@NotBlank(message = "Mã dịch vụ không được để trống") String> serviceCodes) {
}
