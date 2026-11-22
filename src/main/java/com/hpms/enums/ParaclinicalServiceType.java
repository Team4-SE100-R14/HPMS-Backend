package com.hpms.enums;

/**
 * Kind of a paraclinical service: the two departments that run them. The enum name is the value stored in
 * {@code paraclinical_service.service_type}.
 */
public enum ParaclinicalServiceType {
    /** Xét nghiệm */
    LABORATORY,
    /** Chẩn đoán hình ảnh */
    IMAGING
}
