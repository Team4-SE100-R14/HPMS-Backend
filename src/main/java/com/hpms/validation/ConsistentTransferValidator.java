package com.hpms.validation;

import com.hpms.dto.request.transfer.SignTransferRequest;
import com.hpms.enums.AcuityCategory;
import com.hpms.enums.TransferReason;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class ConsistentTransferValidator implements ConstraintValidator<ConsistentTransfer, SignTransferRequest> {

    @Override
    public boolean isValid(SignTransferRequest request, ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        boolean emergency = request.urgency() == AcuityCategory.EMERGENCY;
        boolean valid = check(!emergency || request.escort() != null, context, "escort",
                "Chuyển viện cấp cứu phải có người hộ tống");
        valid &= check(!emergency || request.destinationContact() != null, context, "destinationContact",
                "Chuyển viện cấp cứu phải có người đã liên hệ tại cơ sở tiếp nhận");
        valid &= check(request.reason() != TransferReason.BEYOND_CAPABILITY || request.consultationOpinion() != null,
                context, "consultationOpinion", "Vui lòng nhập ý kiến hội chẩn");
        valid &= check(request.reason() != TransferReason.PATIENT_REQUEST || request.requestedBy() != null,
                context, "requestedBy", "Vui lòng nhập tên người yêu cầu chuyển viện");
        return valid;
    }

    /** Reports the message on the field when the rule does not hold. */
    private static boolean check(boolean holds, ConstraintValidatorContext context, String field, String message) {
        if (!holds) {
            context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
        }
        return holds;
    }
}
