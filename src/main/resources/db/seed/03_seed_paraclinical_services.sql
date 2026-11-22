-- ==============================================================================
-- HPMS Seed Data: 03_seed_paraclinical_services.sql
-- Description: Internal paraclinical service catalog (UC-CLS-01 assumes it is set up in advance)
-- Scope: 3 laboratory tests and 3 imaging studies, the services offered by the prototype's order form.
-- The service_code values are stable identifiers: the API orders a service by its code, not by its name.
-- Safe to run more than once.
-- ==============================================================================

INSERT INTO paraclinical_service (service_code, service_name, service_type, description, requires_media_attachment, is_active)
VALUES
    ('XN-CBC',      'Công thức máu toàn phần (CBC)',  'LABORATORY', 'Đếm số lượng hồng cầu, bạch cầu, tiểu cầu và huyết sắc tố',       FALSE, TRUE),
    ('XN-SINHHOA',  'Sinh hóa máu',                   'LABORATORY', 'Bộ chỉ số sinh hóa máu cơ bản (chức năng gan, thận, mỡ máu)',      FALSE, TRUE),
    ('XN-DUONGHUYET', 'Đường huyết',                 'LABORATORY', 'Định lượng glucose trong máu',                                      FALSE, TRUE),
    ('CDHA-XQ-NGUC', 'Chụp X-quang ngực thẳng',       'IMAGING',    'X-quang ngực tư thế thẳng',                                         TRUE,  TRUE),
    ('CDHA-SA-BUNG', 'Siêu âm ổ bụng tổng quát',      'IMAGING',    'Siêu âm gan, mật, tụy, lách, thận và các tạng trong ổ bụng',        TRUE,  TRUE),
    ('CDHA-CT-NGUC', 'Chụp cắt lớp vi tính lồng ngực', 'IMAGING',   'CT lồng ngực; lưu các ảnh key-image, không lưu cả khối dữ liệu',    TRUE,  TRUE)
ON CONFLICT (service_code) DO NOTHING;
