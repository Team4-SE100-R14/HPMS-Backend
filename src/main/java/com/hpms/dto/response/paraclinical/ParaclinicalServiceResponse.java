package com.hpms.dto.response.paraclinical;

/** One entry of the paraclinical service catalog a doctor chooses from. */
public record ParaclinicalServiceResponse(
        String serviceCode,
        String serviceName,
        String serviceType,
        String description,
        boolean requiresMediaAttachment) {
}
