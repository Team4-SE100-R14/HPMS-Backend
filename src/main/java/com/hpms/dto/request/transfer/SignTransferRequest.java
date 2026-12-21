package com.hpms.dto.request.transfer;

import com.hpms.constant.TransferConstants;
import com.hpms.enums.AcuityCategory;
import com.hpms.enums.EscortTitle;
import com.hpms.enums.TransferReason;
import com.hpms.enums.TransferValidity;
import com.hpms.enums.TransportMeans;
import com.hpms.util.TextUtil;
import com.hpms.validation.ConsistentTransfer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What the doctor adds to a transfer form; the patient and the medical summary are read by the server. The
 * edges of every text are trimmed before the limits are checked and an empty optional text counts as not sent.
 *
 * @param destinationContact       who was contacted at the other hospital; required for an emergency
 * @param consultationOpinion      required when this hospital cannot give the treatment
 * @param requestedBy              required when the patient or the representative asks for the transfer
 * @param insuranceNoticeConfirmed whether an insured patient who asks for the transfer was told of the coverage
 * @param escort                   who travels with the patient; required for an emergency
 * @param explainedTo              the patient or the representative the transfer was explained to
 * @param insuranceValidity        how long the form stands for the insurance; ten working days when not sent
 */
@ConsistentTransfer
public record SignTransferRequest(
        @NotBlank(message = "Vui lòng nhập cơ sở tiếp nhận")
        @Size(max = TransferConstants.DESTINATION_NAME_MAX_LENGTH, message = "Tên cơ sở tiếp nhận tối đa 255 ký tự")
        String destinationName,
        @Size(max = TransferConstants.ADDRESS_MAX_LENGTH, message = "Địa chỉ cơ sở tiếp nhận tối đa 500 ký tự")
        String destinationAddress,
        @Valid
        DestinationContact destinationContact,
        @NotNull(message = "Vui lòng chọn mức độ chuyển viện")
        AcuityCategory urgency,
        @NotNull(message = "Vui lòng chọn lý do chuyển viện")
        TransferReason reason,
        @Size(min = TransferConstants.TEXT_MIN_LENGTH, max = TransferConstants.TEXT_MAX_LENGTH,
                message = "Ý kiến hội chẩn phải từ 10 đến 2000 ký tự")
        String consultationOpinion,
        @Size(max = TransferConstants.PERSON_NAME_MAX_LENGTH, message = "Tên người yêu cầu tối đa 100 ký tự")
        String requestedBy,
        Boolean insuranceNoticeConfirmed,
        @NotBlank(message = "Vui lòng nhập tình trạng người bệnh lúc chuyển")
        @Size(min = TransferConstants.TEXT_MIN_LENGTH, max = TransferConstants.TEXT_MAX_LENGTH,
                message = "Tình trạng lúc chuyển phải từ 10 đến 2000 ký tự")
        String conditionAtTransfer,
        @NotBlank(message = "Vui lòng nhập hướng điều trị")
        @Size(min = TransferConstants.TEXT_MIN_LENGTH, max = TransferConstants.TEXT_MAX_LENGTH,
                message = "Hướng điều trị phải từ 10 đến 2000 ký tự")
        String treatmentPlan,
        @Size(max = TransferConstants.TEXT_MAX_LENGTH, message = "Phương pháp, thủ thuật đã làm tối đa 2000 ký tự")
        String proceduresPerformed,
        @NotNull(message = "Vui lòng chọn phương tiện vận chuyển")
        TransportMeans transport,
        @Valid
        Escort escort,
        @NotBlank(message = "Vui lòng nhập tên người được giải thích")
        @Size(max = TransferConstants.PERSON_NAME_MAX_LENGTH, message = "Tên người được giải thích tối đa 100 ký tự")
        String explainedTo,
        TransferValidity insuranceValidity
) {

    /** Trims the edges before validation. */
    public SignTransferRequest {
        destinationName = TextUtil.blankToNull(destinationName);
        destinationAddress = TextUtil.blankToNull(destinationAddress);
        consultationOpinion = TextUtil.blankToNull(consultationOpinion);
        requestedBy = TextUtil.blankToNull(requestedBy);
        conditionAtTransfer = TextUtil.blankToNull(conditionAtTransfer);
        treatmentPlan = TextUtil.blankToNull(treatmentPlan);
        proceduresPerformed = TextUtil.blankToNull(proceduresPerformed);
        explainedTo = TextUtil.blankToNull(explainedTo);
    }

    /** The person at the other hospital who agreed to take the patient. */
    public record DestinationContact(
            @NotBlank(message = "Vui lòng nhập tên người đã liên hệ")
            @Size(max = TransferConstants.PERSON_NAME_MAX_LENGTH, message = "Tên người đã liên hệ tối đa 100 ký tự")
            String fullName,
            @NotBlank(message = "Vui lòng nhập số điện thoại người đã liên hệ")
            @Pattern(regexp = TransferConstants.PHONE_PATTERN, message = "Số điện thoại người đã liên hệ không hợp lệ")
            String phone
    ) {

        public DestinationContact {
            fullName = TextUtil.blankToNull(fullName);
            phone = TextUtil.blankToNull(phone);
        }
    }

    /** The health worker who travels with the patient. */
    public record Escort(
            @NotBlank(message = "Vui lòng nhập tên người hộ tống")
            @Size(max = TransferConstants.PERSON_NAME_MAX_LENGTH, message = "Tên người hộ tống tối đa 100 ký tự")
            String fullName,
            @NotNull(message = "Vui lòng chọn chức danh người hộ tống")
            EscortTitle title,
            @NotBlank(message = "Vui lòng nhập trình độ chuyên môn người hộ tống")
            @Size(max = TransferConstants.QUALIFICATION_MAX_LENGTH, message = "Trình độ chuyên môn tối đa 255 ký tự")
            String qualification
    ) {

        public Escort {
            fullName = TextUtil.blankToNull(fullName);
            qualification = TextUtil.blankToNull(qualification);
        }
    }
}
