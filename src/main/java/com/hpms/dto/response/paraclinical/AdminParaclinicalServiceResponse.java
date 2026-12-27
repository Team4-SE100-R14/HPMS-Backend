package com.hpms.dto.response.paraclinical;

/** Administrative view of a paraclinical service catalog item (including active status). */
public record AdminParaclinicalServiceResponse(
        String serviceCode,
        String serviceName,
        String serviceType,
        String description,
        boolean requiresMediaAttachment,
        boolean isActive) {
}
