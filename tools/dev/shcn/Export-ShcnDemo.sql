SELECT (SELECT 'shcn.demo.2520.v1' AS package,
 d.tiet_uu_tien_dau firstPeriod,d.tiet_uu_tien_cuoi lastPeriod,
 JSON_QUERY(m.cau_hinh_hanh_chinh) template,
 (SELECT s.ma_muc code,s.tieu_de title,s.loai_muc kind,s.bat_buoc required,s.la_muc_he_thong systemSection,
 s.thu_tu_hien_thi position,JSON_QUERY(s.cau_hinh_truong) fields
 FROM shcn.shcn_muc_bien_ban s WHERE s.ma_mau=m.id ORDER BY s.thu_tu_hien_thi FOR JSON PATH) sections,
 (SELECT a.loai_doi_tuong kind,a.ma_doi_tuong code,a.hinh_thuc mode,a.tu_ngay starts,a.den_ngay ends
 FROM shcn.shcn_doi_tuong_ap_dung a WHERE a.ma_dot=d.id ORDER BY a.loai_doi_tuong,a.ma_doi_tuong FOR JSON PATH) audiences,
 (SELECT l.ma_lop classCode,l.ma_giao_vien teacher,l.ma_khoa faculty,a.loai_doi_tuong kind,a.ma_doi_tuong audience,
 l.ngay_hop meeting,l.tiet_dau firstPeriod,l.tiet_cuoi lastPeriod,l.ma_phong room,
 (SELECT COUNT(*) FROM shcn.shcn_kien_nghi k WHERE k.ma_bien_ban=b.id AND k.loai_ban_ghi='GOC' AND k.loai_nguoi_de_xuat='GVCN') teacherNotes
 FROM shcn.shcn_lich_hop_lop l
 JOIN shcn.shcn_doi_tuong_ap_dung a ON a.id=l.ma_doi_tuong_ap_dung AND a.ma_dot=d.id
 JOIN shcn.shcn_phan_cong_gvcn_khoa p ON p.id=l.ma_phan_cong_khoa AND p.ma_lop=l.ma_lop AND p.ma_giao_vien=l.ma_giao_vien
 JOIN shcn.shcn_tong_hop_nguon_khoa n ON n.ma_danh_sach_khoa=p.ma_danh_sach_khoa AND n.ma_danh_sach_tong_hop=t.id AND n.ma_khoa=l.ma_khoa
 JOIN shcn.shcn_bien_ban_lop b ON b.ma_lich_hop=l.id AND b.ma_dot=d.id AND b.trang_thai='HOAN_TAT'
 WHERE l.ma_dot=d.id AND l.trang_thai_xep_lich='DA_XEP_LICH' ORDER BY l.ma_lop FOR JSON PATH) classes
 FROM shcn.shcn_dot_sinh_hoat d
 JOIN shcn.shcn_danh_sach_phan_cong_tong_hop t ON t.id=d.ma_danh_sach_phan_cong_tong_hop AND t.trang_thai='CO_HIEU_LUC'
 JOIN shcn.shcn_mau_bien_ban m ON m.ma_dot=d.id AND m.trang_thai='DA_KHOA'
 WHERE d.id=10071 AND d.ma_hoc_ky='2520' AND d.trang_thai='DA_PHAT_HANH'
 FOR JSON PATH, WITHOUT_ARRAY_WRAPPER) payload
