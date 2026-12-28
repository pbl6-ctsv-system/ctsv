-- Đối chiếu sau seed, chỉ đọc. Chọn ctsv_dev trong SSMS.
IF DB_NAME()<>N'ctsv_dev' THROW 52000,N'Chọn ctsv_dev.',1;
SELECT k.ma,COUNT(DISTINCT g.id) so_nhom,COUNT(v.chuong_trinh_dao_tao_id) so_ctdt
FROM dbo.hb_nhom_ctdt g JOIN dbo.khoa_hoc k ON k.id=g.khoa_hoc_id
LEFT JOIN dbo.hb_nhom_ctdt_thanh_vien v ON v.nhom_ctdt_id=g.id
WHERE g.da_xoa=0 AND k.ma BETWEEN 'K20' AND 'K26' GROUP BY k.ma ORDER BY k.ma;
SELECT COUNT(DISTINCT t.ID) tai_khoan,COUNT(DISTINCT s.id) sinh_vien
FROM dbo.TaiKhoan t JOIN dbo.dinh_danh_dang_nhap d ON TRY_CONVERT(uniqueidentifier,d.ma_chu_the_dang_nhap)=t.ID
JOIN dbo.sinh_vien s ON s.nguoi_dung_id=d.nguoi_dung_id
WHERE t.TenDangNhapChuanHoa LIKE N'demo.hb.[01][0-9]';
SELECT h.ma,d.id,d.so_dot,d.trang_thai,d.pham_vi_hien_tai_id,run.id lan_xet,run.trang_thai tinh_trang_chay
FROM dbo.kkht_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id
OUTER APPLY (SELECT TOP(1) l.id,l.trang_thai FROM dbo.kkht_lan_xet l WHERE l.dot_xet_id=d.id ORDER BY l.id DESC) run
WHERE h.ma IN('2510','2520') ORDER BY h.ma,d.so_dot;
SELECT n.ten_hb,COUNT(DISTINCT a.id) ho_so,COUNT(DISTINCT a.sinh_vien_id) sinh_vien,
 COUNT(DISTINCT l.id) lan_nop,COUNT(DISTINCT f.tep_id) tep,
 COUNT(DISTINCT CASE WHEN t.trang_thai_luu_tru='available' AND t.nguoi_so_huu_id=a.nguoi_nop_id THEN t.id END) tep_dung_chu,
 COUNT(DISTINCT k.ho_so_tt_id) co_du_kien
FROM dbo.hbtt_thong_bao n JOIN dbo.hb_form_phien_ban b ON b.id=n.form_id
LEFT JOIN dbo.hbtt_ho_so a ON a.thong_bao_tt_id=n.id
LEFT JOIN dbo.hbtt_lan_nop_ho_so l ON l.ho_so_tt_id=a.id
LEFT JOIN dbo.hbtt_tep_ho_so f ON f.lan_nop_id=l.id
LEFT JOIN dbo.tep_dinh_kem t ON t.id=f.tep_id
LEFT JOIN dbo.hbtt_ket_qua_du_kien k ON k.ho_so_tt_id=a.id
WHERE b.ma_form='bm_hb_demo_dev_v1' GROUP BY n.ten_hb ORDER BY n.ten_hb;
-- available chỉ xác nhận metadata. Mở PDF trong giao diện để kiểm tra kho tệp.

