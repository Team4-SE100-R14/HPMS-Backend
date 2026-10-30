-- ==============================================================================
-- HPMS (Hospital & Patient Management System) - Database Migration
-- Flyway Script: V1__init_hpms_schema.sql
-- Target Database: PostgreSQL 16.1
-- Description: Initializes 15 core domain entities, web appointment scheduling,
--              and the append-only system audit log (NhatKyHeThong).
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. Patient & Human Entity Group (Nguoi, NhanVienYTe, BenhNhan, HoSoSucKhoe, etc.)
-- ------------------------------------------------------------------------------

-- Base Person Entity (Abstract Nguoi attributes)
CREATE TABLE nguoi (
    ma_dinh_danh VARCHAR(50) PRIMARY KEY,
    ho_ten VARCHAR(100) NOT NULL,
    ngay_sinh DATE NOT NULL,
    gioi_tinh VARCHAR(10) NOT NULL CHECK (gioi_tinh IN ('Nam', 'Nu', 'Khac')),
    so_cccd VARCHAR(12) UNIQUE,
    so_dien_thoai VARCHAR(15) NOT NULL,
    dia_chi VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_nguoi_ngay_sinh CHECK (ngay_sinh < CURRENT_DATE)
);

-- Medical Personnel / System Users (NhanVienYTe)
CREATE TABLE nhan_vien_y_te (
    ma_nhan_vien VARCHAR(20) PRIMARY KEY, -- Format: NV-xxxx
    ma_dinh_danh VARCHAR(50) NOT NULL UNIQUE REFERENCES nguoi(ma_dinh_danh) ON DELETE RESTRICT,
    vai_tro VARCHAR(30) NOT NULL CHECK (vai_tro IN ('Admin', 'NhanVienTiepDon', 'BacSi', 'DieuDuong', 'KyThuatVienCLS')),
    khoa_phong TEXT ARRAY NOT NULL DEFAULT ARRAY[],
    chung_chi_hanh_nghe VARCHAR(50),
    trang_thai_hoat_dong BOOLEAN NOT NULL DEFAULT TRUE,
    ten_dang_nhap VARCHAR(50) NOT NULL UNIQUE,
    mat_khau_hash VARCHAR(255) NOT NULL,
    mfa_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    mfa_enrolled BOOLEAN NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted VARCHAR(255),
    backup_codes_hash TEXT ARRAY DEFAULT ARRAY[],
    backup_codes_remaining INT NOT NULL DEFAULT 0 CHECK (backup_codes_remaining >= 0 AND backup_codes_remaining <= 8),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Patient Entity (BenhNhan)
CREATE TABLE benh_nhan (
    ma_benh_nhan VARCHAR(20) PRIMARY KEY, -- Format: BN-xxxx
    ma_dinh_danh VARCHAR(50) NOT NULL UNIQUE REFERENCES nguoi(ma_dinh_danh) ON DELETE RESTRICT,
    so_bhyt VARCHAR(20) UNIQUE,
    nhom_mau VARCHAR(5) CHECK (nhom_mau IN ('A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-')),
    nguoi_lien_he_khan_cap VARCHAR(100) NOT NULL,
    so_dt_lien_he_khan_cap VARCHAR(15) NOT NULL,
    ngay_dang_ky DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Lifelong Health Record (HoSoSucKhoe)
CREATE TABLE ho_so_suc_khoe (
    ma_ho_so VARCHAR(20) PRIMARY KEY, -- Format: HSSK-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL UNIQUE REFERENCES benh_nhan(ma_benh_nhan) ON DELETE RESTRICT,
    ngay_khoi_tao DATE NOT NULL DEFAULT CURRENT_DATE,
    trang_thai_ho_so VARCHAR(30) NOT NULL DEFAULT 'DangHoatDong' CHECK (trang_thai_ho_so IN ('DangHoatDong', 'DaKhoa')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Medical History (TienSuBenhLy)
CREATE TABLE tien_su_benh_ly (
    ma_tien_su VARCHAR(20) PRIMARY KEY, -- Format: TS-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE CASCADE,
    ten_benh_ly VARCHAR(255) NOT NULL,
    ngay_chan_doan DATE NOT NULL,
    mo_ta TEXT,
    trang_thai VARCHAR(30) NOT NULL CHECK (trang_thai IN ('DangMac', 'TienSu', 'DaDieuTri')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_ts_ngay_chan_doan CHECK (ngay_chan_doan <= CURRENT_DATE)
);

-- Drug Allergy History (TienSuDiUngThuoc)
CREATE TABLE tien_su_di_ung_thuoc (
    ma_di_ung VARCHAR(20) PRIMARY KEY, -- Format: DU-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE CASCADE,
    ten_hoat_chat VARCHAR(255) NOT NULL,
    muc_do VARCHAR(30) NOT NULL CHECK (muc_do IN ('Nhe', 'TrungBinh', 'SocPhanVe')),
    bieu_hien_lam_sang TEXT,
    ngay_ghi_nhan DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_diung_ngay_ghi_nhan CHECK (ngay_ghi_nhan <= CURRENT_DATE)
);

-- ------------------------------------------------------------------------------
-- 2. Patient Web Portal & Outpatient Examination Group
-- ------------------------------------------------------------------------------

-- Outpatient Appointment Scheduling (CuocHen / LichHen)
CREATE TABLE cuoc_hen (
    ma_lich_hen VARCHAR(20) PRIMARY KEY, -- Format: LH-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE CASCADE,
    bac_si_kham VARCHAR(20) REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE SET NULL,
    khoa_phong VARCHAR(100) NOT NULL,
    ngay_gio_hen TIMESTAMP WITH TIME ZONE NOT NULL,
    ly_do_kham TEXT NOT NULL,
    trang_thai VARCHAR(30) NOT NULL DEFAULT 'DaDat' CHECK (trang_thai IN ('ChoXacNhan', 'DaDat', 'DaDen', 'DaHuy', 'DaKham')),
    ghi_chu TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Outpatient Clinical Examination (PhieuKham)
CREATE TABLE phieu_kham (
    ma_phieu_kham VARCHAR(20) PRIMARY KEY, -- Format: PK-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE RESTRICT,
    bac_si_kham VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    thoi_gian_kham TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ly_do_kham TEXT NOT NULL,
    trieu_chung_lam_sang TEXT NOT NULL,
    ma_benh_icd10 VARCHAR(20),
    ten_benh_chuan_doan VARCHAR(255),
    ket_luan_dieu_tri TEXT,
    muc_triage VARCHAR(20) CHECK (muc_triage IN ('Do', 'Cam', 'Vang', 'XanhDuong', 'XanhLa')),
    muc_uu_tien INT CHECK (muc_uu_tien BETWEEN 1 AND 5),
    so_thu_tu INT,
    trang_thai VARCHAR(30) NOT NULL DEFAULT 'DangCho' CHECK (trang_thai IN ('DangCho', 'DangKham', 'ChoKetQuaCLS', 'HoanTat')),
    is_locked BOOLEAN NOT NULL DEFAULT FALSE,
    ghi_chu_khoa VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Post-Lock Clinical Addendum (GhiChuBoSung / Addendum)
CREATE TABLE ghi_chu_bo_sung (
    ma_addendum VARCHAR(20) PRIMARY KEY, -- Format: ADD-xxxx
    ma_phieu_kham VARCHAR(20) NOT NULL REFERENCES phieu_kham(ma_phieu_kham) ON DELETE RESTRICT,
    bac_si_tao VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    thoi_gian_tao TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    noi_dung_bo_sung TEXT NOT NULL,
    ly_do_bo_sung VARCHAR(255) NOT NULL,
    is_locked BOOLEAN NOT NULL DEFAULT TRUE
);

-- Paraclinical Order Request (PhieuChiDinhCLS)
CREATE TABLE phieu_chi_dinh_cls (
    ma_phieu_cls VARCHAR(20) PRIMARY KEY, -- Format: CLS-xxxx
    ma_phieu_kham VARCHAR(20) NOT NULL UNIQUE REFERENCES phieu_kham(ma_phieu_kham) ON DELETE RESTRICT,
    bac_si_chi_dinh VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    ngay_y_lenh TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    chan_doan_so_bo VARCHAR(500) NOT NULL,
    trang_thai_tong_the VARCHAR(30) NOT NULL DEFAULT 'ChoThucHien' CHECK (trang_thai_tong_the IN ('ChoThucHien', 'DangThucHien', 'DaCoKetQua')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Paraclinical Order Detail / Results (ChiTietChiDinhCLS)
CREATE TABLE chi_tiet_chi_dinh_cls (
    ma_chi_tiet_cls VARCHAR(20) PRIMARY KEY, -- Format: CTCLS-xxxx
    ma_phieu_cls VARCHAR(20) NOT NULL REFERENCES phieu_chi_dinh_cls(ma_phieu_cls) ON DELETE CASCADE,
    ten_dich_vu_cls VARCHAR(255) NOT NULL,
    loai_cls VARCHAR(50) NOT NULL CHECK (loai_cls IN ('XetNghiem', 'ChanDoanHinhAnh')),
    ket_qua_dinh_luong VARCHAR(255),
    ket_luan_mo_ta TEXT,
    duong_dan_tep_hinh_anh VARCHAR(500),
    trang_thai_chi_tiet VARCHAR(30) NOT NULL DEFAULT 'ChoThucHien' CHECK (trang_thai_chi_tiet IN ('ChoThucHien', 'DangThucHien', 'DaCoKetQua')),
    thoi_gian_hoan_thanh TIMESTAMP WITH TIME ZONE,
    ky_thuat_vien_thuc_hien VARCHAR(20) REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE SET NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------------------------
-- 3. Medications, E-Prescriptions & Clinical Safety Check Group
-- ------------------------------------------------------------------------------

-- Medication Formulary Catalog (Thuoc)
CREATE TABLE thuoc (
    ma_thuoc VARCHAR(20) PRIMARY KEY, -- Format: TH-xxxx
    ten_thuong_mai VARCHAR(255) NOT NULL,
    hoat_chat_chinh VARCHAR(255) NOT NULL,
    ham_luong VARCHAR(100) NOT NULL,
    don_vi_tinh VARCHAR(50) NOT NULL,
    duong_dung VARCHAR(50) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Electronic Prescription (DonThuoc)
CREATE TABLE don_thuoc (
    ma_don_thuoc VARCHAR(20) PRIMARY KEY, -- Format: DT-xxxx
    ma_phieu_kham VARCHAR(20) NOT NULL REFERENCES phieu_kham(ma_phieu_kham) ON DELETE RESTRICT,
    bac_si_ke_don VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    ngay_ke_don TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    loi_dan_bac_si VARCHAR(500),
    trang_thai VARCHAR(30) NOT NULL DEFAULT 'DangSoan' CHECK (trang_thai IN ('DangSoan', 'DaKhoa', 'DaHuy')),
    ma_don_thuoc_goc VARCHAR(20) REFERENCES don_thuoc(ma_don_thuoc) ON DELETE SET NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Prescription Detail Line Items (ChiTietDonThuoc)
CREATE TABLE chi_tiet_don_thuoc (
    ma_chi_tiet_don VARCHAR(20) PRIMARY KEY, -- Format: CTDT-xxxx
    ma_don_thuoc VARCHAR(20) NOT NULL REFERENCES don_thuoc(ma_don_thuoc) ON DELETE CASCADE,
    ma_thuoc VARCHAR(20) NOT NULL REFERENCES thuoc(ma_thuoc) ON DELETE RESTRICT,
    so_luong INT NOT NULL CHECK (so_luong > 0),
    lieu_dung_ngay VARCHAR(255) NOT NULL,
    so_ngay_uong INT NOT NULL CHECK (so_ngay_uong >= 1),
    ly_do_lam_sang TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Medication Safety Check Result (KetQuaKiemTraAnToanThuoc - Allergy & DDI Evaluation)
CREATE TABLE ket_qua_kiem_tra_an_toan_thuoc (
    ma_ket_qua_kiem_tra VARCHAR(20) PRIMARY KEY, -- Format: KQAT-xxxx
    ma_don_thuoc VARCHAR(20) NOT NULL REFERENCES don_thuoc(ma_don_thuoc) ON DELETE CASCADE,
    thoi_gian_kiem_tra TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ket_qua_di_ung VARCHAR(50),
    muc_do_di_ung VARCHAR(50),
    ket_qua_tuong_tac VARCHAR(50),
    muc_do_tuong_tac VARCHAR(50),
    danh_sach_canh_bao JSONB DEFAULT '[]'::jsonb,
    quyet_dinh_xu_ly VARCHAR(30) NOT NULL CHECK (quyet_dinh_xu_ly IN ('ChoPhep', 'CanhBao', 'Chan')),
    ly_do_lam_sang TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------------------------
-- 4. Inpatient Treatment & Bed Management Group
-- ------------------------------------------------------------------------------

-- Inpatient Medical Record (BenhAnNoiTru)
CREATE TABLE benh_an_noi_tru (
    ma_benh_an VARCHAR(20) PRIMARY KEY, -- Format: BA-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE RESTRICT,
    ma_ho_so VARCHAR(20) NOT NULL REFERENCES ho_so_suc_khoe(ma_ho_so) ON DELETE RESTRICT,
    ngay_nhap_vien TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ngay_xuat_vien TIMESTAMP WITH TIME ZONE,
    khoa_dieu_tri VARCHAR(100) NOT NULL,
    chuan_doan_nhap_vien VARCHAR(255) NOT NULL,
    trang_thai VARCHAR(30) NOT NULL DEFAULT 'KhoiTao' CHECK (trang_thai IN ('KhoiTao', 'DangDieuTri', 'DaXuatVien')),
    bac_si_phu_trach VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_ba_xuat_vien CHECK (ngay_xuat_vien IS NULL OR ngay_xuat_vien >= ngay_nhap_vien)
);

-- Hospital Bed Master (GiuongBenh)
CREATE TABLE giuong_benh (
    ma_giuong VARCHAR(20) PRIMARY KEY, -- Format: GB-xxxx
    so_phong VARCHAR(50) NOT NULL,
    khoa_phong VARCHAR(100) NOT NULL,
    trang_thai_giuong VARCHAR(30) NOT NULL DEFAULT 'Trong' CHECK (trang_thai_giuong IN ('Trong', 'DangSuDung', 'ChoKhuKhuan', 'BaoTri')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Bed Allocation & Transfer History (LichSuSuDungGiuong)
CREATE TABLE lich_su_su_dung_giuong (
    ma_lich_su_giuong VARCHAR(20) PRIMARY KEY, -- Format: LSG-xxxx
    ma_benh_an VARCHAR(20) NOT NULL REFERENCES benh_an_noi_tru(ma_benh_an) ON DELETE CASCADE,
    ma_giuong VARCHAR(20) NOT NULL REFERENCES giuong_benh(ma_giuong) ON DELETE RESTRICT,
    thoi_gian_nhan_giuong TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    thoi_gian_tra_giuong TIMESTAMP WITH TIME ZONE,
    ly_do_ket_thuc VARCHAR(50) CHECK (ly_do_ket_thuc IN ('XuatVien', 'ChuyenKhoa', 'ChuyenGiuong')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_bed_history_time CHECK (thoi_gian_tra_giuong IS NULL OR thoi_gian_tra_giuong >= thoi_gian_nhan_giuong)
);

-- Inpatient Daily Progress Notes (DienBienBenh)
CREATE TABLE dien_bien_benh (
    ma_dien_bien VARCHAR(20) PRIMARY KEY, -- Format: DB-xxxx
    ma_benh_an VARCHAR(20) NOT NULL REFERENCES benh_an_noi_tru(ma_benh_an) ON DELETE CASCADE,
    bac_si_ghi_nhan VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    thoi_gian_ghi_nhan TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    dien_bien_lam_sang TEXT NOT NULL,
    y_lenh_dieu_tri TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------------------------
-- 5. Real-Time Vital Signs & Emergency Medical Alert Group
-- ------------------------------------------------------------------------------

-- Vital Signs Record (PhieuSinhHieu - NEWS2 / Triage Subject)
CREATE TABLE phieu_sinh_hieu (
    ma_sinh_hieu VARCHAR(20) PRIMARY KEY, -- Format: SH-xxxx
    ma_benh_nhan VARCHAR(20) NOT NULL REFERENCES benh_nhan(ma_benh_nhan) ON DELETE RESTRICT,
    ma_phieu_kham VARCHAR(20) REFERENCES phieu_kham(ma_phieu_kham) ON DELETE SET NULL,
    ma_benh_an VARCHAR(20) REFERENCES benh_an_noi_tru(ma_benh_an) ON DELETE SET NULL,
    dieu_duong_ghi_nhan VARCHAR(20) NOT NULL REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE RESTRICT,
    loai_do VARCHAR(30) NOT NULL CHECK (loai_do IN ('TiepNhan', 'NoiTru')),
    thoi_gian_do TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    mach INT CHECK (mach BETWEEN 0 AND 300),
    nhiet_do NUMERIC(4,1) CHECK (nhiet_do BETWEEN 30.0 AND 45.0),
    huyet_ap_tam_thu INT CHECK (huyet_ap_tam_thu BETWEEN 40 AND 300),
    huyet_ap_tam_truong INT CHECK (huyet_ap_tam_truong BETWEEN 20 AND 200),
    nhip_tho INT CHECK (nhip_tho BETWEEN 0 AND 80),
    spo2 NUMERIC(4,1) CHECK (spo2 BETWEEN 0.0 AND 100.0),
    y_thuc VARCHAR(5) NOT NULL CHECK (y_thuc IN ('A', 'V', 'P', 'U')),
    co_tho_oxy BOOLEAN NOT NULL DEFAULT FALSE,
    diem_news2 INT CHECK (diem_news2 >= 0),
    muc_triage VARCHAR(20) CHECK (muc_triage IN ('Do', 'Cam', 'Vang', 'XanhDuong', 'XanhLa')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Real-Time Medical Alert (CanhBaoYTe - Observer Notification Event)
CREATE TABLE canh_bao_y_te (
    ma_canh_bao VARCHAR(20) PRIMARY KEY, -- Format: CB-xxxx
    ma_sinh_hieu VARCHAR(20) NOT NULL REFERENCES phieu_sinh_hieu(ma_sinh_hieu) ON DELETE CASCADE,
    thoi_gian_phat_hien TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    muc_do_canh_bao VARCHAR(20) NOT NULL CHECK (muc_do_canh_bao IN ('Red', 'Orange', 'Yellow', 'Blue', 'Green')),
    noi_dung_canh_bao TEXT NOT NULL,
    vi_tri_benh_nhan VARCHAR(255),
    kenh_thong_bao VARCHAR(50) DEFAULT 'SSE',
    trang_thai_xu_ly VARCHAR(30) NOT NULL DEFAULT 'PhatRa' CHECK (trang_thai_xu_ly IN ('PhatRa', 'DaTiepNhan', 'DaXuLy')),
    thoi_gian_phan_hoi TIMESTAMP WITH TIME ZONE,
    nguoi_xu_ly VARCHAR(20) REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE SET NULL,
    ghi_chu_xu_ly TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------------------------
-- 6. System Audit Log Group (Append-Only NhatKyHeThong)
-- ------------------------------------------------------------------------------

-- System Audit Log (NhatKyHeThong)
CREATE TABLE nhat_ky_he_thong (
    ma_nhat_ky BIGSERIAL PRIMARY KEY,
    nguoi_thuc_hien VARCHAR(20) REFERENCES nhan_vien_y_te(ma_nhan_vien) ON DELETE SET NULL,
    ten_nguoi_thuc_hien VARCHAR(100),
    vai_tro_nguoi_thuc_hien VARCHAR(50),
    thoi_gian_thuc_hien TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    hanh_dong VARCHAR(50) NOT NULL CHECK (hanh_dong IN ('Login', 'Logout', 'View', 'Add', 'Update', 'Cancel', 'Lock', 'AutoLock', 'Delete', 'Export')),
    doi_tuong_du_lieu VARCHAR(100) NOT NULL,
    ma_doi_tuong VARCHAR(50),
    ket_qua VARCHAR(20) NOT NULL CHECK (ket_qua IN ('ThanhCong', 'ThatBai')),
    dia_chi_ip VARCHAR(45),
    noi_dung_thay_doi JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------------------------
-- 7. High-Performance Indexing Strategy
-- ------------------------------------------------------------------------------

-- Indexes for Person, Staff, and Patient lookups
CREATE INDEX idx_nguoi_so_cccd ON nguoi(so_cccd);
CREATE INDEX idx_nguoi_so_dien_thoai ON nguoi(so_dien_thoai);
CREATE INDEX idx_nguoi_ho_ten ON nguoi(ho_ten);
CREATE INDEX idx_nhan_vien_ten_dang_nhap ON nhan_vien_y_te(ten_dang_nhap);
CREATE INDEX idx_nhan_vien_vai_tro ON nhan_vien_y_te(vai_tro);
CREATE INDEX idx_benh_nhan_so_bhyt ON benh_nhan(so_bhyt);
CREATE INDEX idx_ho_so_suc_khoe_benh_nhan ON ho_so_suc_khoe(ma_benh_nhan);
CREATE INDEX idx_tien_su_benh_ly_benh_nhan ON tien_su_benh_ly(ma_benh_nhan);
CREATE INDEX idx_tien_su_di_ung_benh_nhan ON tien_su_di_ung_thuoc(ma_benh_nhan);

-- Indexes for Appointments & Outpatient Consultations
CREATE INDEX idx_cuoc_hen_benh_nhan ON cuoc_hen(ma_benh_nhan);
CREATE INDEX idx_cuoc_hen_bac_si ON cuoc_hen(bac_si_kham);
CREATE INDEX idx_cuoc_hen_ngay_gio ON cuoc_hen(ngay_gio_hen);
CREATE INDEX idx_cuoc_hen_trang_thai ON cuoc_hen(trang_thai);
CREATE INDEX idx_phieu_kham_benh_nhan ON phieu_kham(ma_benh_nhan);
CREATE INDEX idx_phieu_kham_bac_si ON phieu_kham(bac_si_kham);
CREATE INDEX idx_phieu_kham_thoi_gian ON phieu_kham(thoi_gian_kham);
CREATE INDEX idx_phieu_kham_trang_thai ON phieu_kham(trang_thai);
CREATE INDEX idx_phieu_kham_is_locked ON phieu_kham(is_locked);
CREATE INDEX idx_ghi_chu_bo_sung_phieu_kham ON ghi_chu_bo_sung(ma_phieu_kham);

-- Indexes for Paraclinical Diagnostics
CREATE INDEX idx_phieu_cls_phieu_kham ON phieu_chi_dinh_cls(ma_phieu_kham);
CREATE INDEX idx_phieu_cls_trang_thai ON phieu_chi_dinh_cls(trang_thai_tong_the);
CREATE INDEX idx_chi_tiet_cls_phieu_cls ON chi_tiet_chi_dinh_cls(ma_phieu_cls);
CREATE INDEX idx_chi_tiet_cls_trang_thai ON chi_tiet_chi_dinh_cls(trang_thai_chi_tiet);

-- Indexes for Medication Catalog, Prescriptions & Safety Evaluations
CREATE INDEX idx_thuoc_ten_thuong_mai ON thuoc(ten_thuong_mai);
CREATE INDEX idx_thuoc_hoat_chat ON thuoc(hoat_chat_chinh);
CREATE INDEX idx_don_thuoc_phieu_kham ON don_thuoc(ma_phieu_kham);
CREATE INDEX idx_don_thuoc_bac_si ON don_thuoc(bac_si_ke_don);
CREATE INDEX idx_don_thuoc_trang_thai ON don_thuoc(trang_thai);
CREATE INDEX idx_chi_tiet_don_thuoc_don ON chi_tiet_don_thuoc(ma_don_thuoc);
CREATE INDEX idx_chi_tiet_don_thuoc_thuoc ON chi_tiet_don_thuoc(ma_thuoc);
CREATE INDEX idx_ket_qua_an_toan_don_thuoc ON ket_qua_kiem_tra_an_toan_thuoc(ma_don_thuoc);

-- Indexes for Inpatient Treatment, Bed Tracking & Notes
CREATE INDEX idx_benh_an_noi_tru_benh_nhan ON benh_an_noi_tru(ma_benh_nhan);
CREATE INDEX idx_benh_an_noi_tru_ho_so ON benh_an_noi_tru(ma_ho_so);
CREATE INDEX idx_benh_an_noi_tru_bac_si ON benh_an_noi_tru(bac_si_phu_trach);
CREATE INDEX idx_benh_an_noi_tru_trang_thai ON benh_an_noi_tru(trang_thai);
CREATE INDEX idx_giuong_benh_khoa_phong ON giuong_benh(khoa_phong);
CREATE INDEX idx_giuong_benh_trang_thai ON giuong_benh(trang_thai_giuong);
CREATE INDEX idx_lich_su_giuong_benh_an ON lich_su_su_dung_giuong(ma_benh_an);
CREATE INDEX idx_lich_su_giuong_giuong ON lich_su_su_dung_giuong(ma_giuong);
CREATE INDEX idx_dien_bien_benh_benh_an ON dien_bien_benh(ma_benh_an);

-- Indexes for Vital Signs & Emergency Alerts
CREATE INDEX idx_phieu_sinh_hieu_benh_nhan ON phieu_sinh_hieu(ma_benh_nhan);
CREATE INDEX idx_phieu_sinh_hieu_phieu_kham ON phieu_sinh_hieu(ma_phieu_kham);
CREATE INDEX idx_phieu_sinh_hieu_benh_an ON phieu_sinh_hieu(ma_benh_an);
CREATE INDEX idx_phieu_sinh_hieu_thoi_gian ON phieu_sinh_hieu(thoi_gian_do);
CREATE INDEX idx_phieu_sinh_hieu_news2 ON phieu_sinh_hieu(diem_news2);
CREATE INDEX idx_canh_bao_sinh_hieu ON canh_bao_y_te(ma_sinh_hieu);
CREATE INDEX idx_canh_bao_muc_do ON canh_bao_y_te(muc_do_canh_bao);
CREATE INDEX idx_canh_bao_trang_thai ON canh_bao_y_te(trang_thai_xu_ly);
CREATE INDEX idx_canh_bao_thoi_gian ON canh_bao_y_te(thoi_gian_phat_hien);

-- Indexes for System Audit Log
CREATE INDEX idx_nhat_ky_thoi_gian ON nhat_ky_he_thong(thoi_gian_thuc_hien);
CREATE INDEX idx_nhat_ky_nguoi_thuc_hien ON nhat_ky_he_thong(nguoi_thuc_hien);
CREATE INDEX idx_nhat_ky_hanh_dong ON nhat_ky_he_thong(hanh_dong);
CREATE INDEX idx_nhat_ky_doi_tuong ON nhat_ky_he_thong(doi_tuong_du_lieu, ma_doi_tuong);
