# Phạm vi sinh viên và lớp SHCN theo học kỳ

Áp dụng từ 26/12/2026. Quy tắc này thay cho cách lấy danh sách lớp từ phân công cố vấn/GVCN trong tài liệu ngày 25/12.

## Quy tắc chọn sinh viên

1. Xác định học kỳ và hệ thống nguồn đang hoạt động. Chỉ xét dữ liệu hiện diện của cùng nguồn. Trong `dbo.du_lieu_hoc_vu_dong_bo`, mỗi sinh viên cần đúng một dòng của kỳ với `hp_dang_ky > 0`. Đếm tất cả các dòng hiện diện trước khi xét số học phần. Thiếu, trùng, null, 0 hoặc âm đều bị loại. Không xét khối lượng, các cờ nghỉ học hay tình trạng tham chiếu của kỳ khác.
2. Kiểm tra hồ sơ `dbo.sinh_vien` và lớp đào tạo hiện tại qua `lop_hien_tai_id`. Chỉ nhận hệ `HT1` trên lớp đào tạo.
3. Tra `dbo.phan_lop_ren_luyen` theo sinh viên và kỳ. Chỉ xét lớp nhận hiện diện có `lop_ghep_nguon = '1'`. Một lớp nhận duy nhất thay thế lớp gốc. Nhiều dòng cùng trỏ một lớp chỉ tính một lần. Nhiều lớp nhận khác nhau thì loại sinh viên vì không xác định được lớp duy nhất. Không có lớp nhận hợp lệ thì dùng lớp đào tạo.
4. Khoa quản lý của lớp sau bước 3 phải hiện diện và có `TRIM(ma_bo_phan_nguon) = '199'`. Tập lớp gồm các lớp còn ít nhất một sinh viên đạt điều kiện. Lớp thường lấy khóa từ `sinh_vien.khoa_hoc_hien_tai_id`. Thiếu ánh xạ khóa thì cảnh báo và không suy từ tên lớp. Chỉ sinh viên thường mới tạo nhóm khóa. Các lớp nhận được gom vào một lựa chọn **Trễ tiến độ** trên giao diện và giữ lịch riêng theo lớp.
5. Kiểm tra GVCN và Lớp trưởng sau khi đã xác định lớp. Không dùng `phan_cong_co_van_lop` hoặc việc đã có tài khoản để loại lớp thiếu phân công. Lớp trưởng phải có phân công `LT` đúng kỳ, thuộc lớp sau khi xác định lại và có tài khoản hợp lệ.

## Các chức năng dùng chung

- Trưởng khoa lập theo năm. Lấy hợp các lớp đủ điều kiện của từng kỳ, khử trùng theo lớp và giới hạn trong khoa. Kế thừa chỉ mang sang các dòng còn thuộc phạm vi. Mẫu số tiến độ nằm ở `soLopHoatDong` của trang danh sách theo năm. `/api/shcn/khoa/lop` hỗ trợ `namHoc`. Khi chưa chọn năm, API phạm vi quyền không trả một mẫu số cho mọi năm.
- Chuyên viên tổng hợp, phân trang, kiểm đủ và tạo PDF theo học kỳ đã chọn. Nếu chỉ chọn năm, dùng hợp các kỳ của năm. Không có dữ liệu đủ điều kiện thì hiển thị 0 lớp. Đối với bản đã có hiệu lực, có thể khôi phục phạm vi từ các dòng khoa gắn với bản đó khi khớp dấu kiểm tra tập dữ liệu của PDF. Nếu không khớp, bảng tra cứu dùng nguồn học kỳ hiện tại. PDF đã ký vẫn là tài liệu gốc.
- Tạo và cập nhật nhóm lớp của đợt dùng cùng kết quả kiểm tra để lập danh sách. Nếu phạm vi đã lưu khác phạm vi tính lại theo nhóm đã chọn, hệ thống báo `SHCN_PHAM_VI_LOP_DA_THAY_DOI` trước khi xếp lịch, lập/trình thông báo hoặc phát hành. Với bản nháp, cập nhật nhóm và lưu lại. Với bản đã ký, giữ lịch và tài liệu cũ, lập đợt mới sau khi xử lý thiếu phân công.
- Tra cứu quyền theo lớp, xem lịch, biên bản và người nhận khi phát hành đều dựa trên lớp của sinh viên đúng kỳ. Quyền động vẫn phải qua Authz và kiểm tra nghiệp vụ từng thao tác.
- Điểm dùng chung nằm ở [SemesterRosterSql.java](../../src/main/java/pbl6/ctsv/shcn/shared/roster/SemesterRosterSql.java). SHCN dùng truy vấn riêng để hỗ trợ nhiều kỳ, chi tiết lớp và Lớp trưởng. Khi thay đổi điều kiện ĐRL, đối chiếu lại từng bộ ID sinh viên, lớp và khoa với `JdbcStudentReferenceRepository` của Foundation.

## Đối chiếu chỉ đọc trên ctsv_dev, kỳ 2520

| Phạm vi | Lớp | Sinh viên |
|---|---:|---:|
| Khóa 2021 | 84 | 1.078 |
| Khóa 2022 | 73 | 2.391 |
| Khóa 2023 | 75 | 2.895 |
| Khóa 2024 | 76 | 3.502 |
| Khóa 2025 | 74 | 3.829 |
| Trễ tiến độ | 14 | 257 |
| **Tổng** | **396** | **13.952** |

So sánh với truy vấn ĐRL theo từng bộ ID cho kết quả 0 chênh lệch. Cả 257 sinh viên khóa 2020 thuộc lớp nhận. Kỳ 2521 trả về 0 lớp.

Nguồn tổng hợp hiện tại đã có GVCN cho **395/396 lớp**. Lớp `1012114` (`23RenLuyen_C1`, 31 sinh viên) còn thiếu. Bản tổng hợp 75 vẫn có 482 dòng và đợt 10070 vẫn có 474 lớp ở trạng thái đã duyệt ký. Chưa chỉnh sửa các bản này.

### 66 lớp cần đối chiếu Lớp trưởng

Trong 396 lớp có 330 lớp với đúng một Lớp trưởng hợp lệ. Hai lớp `24PFIEV1` và `24PFIEV2` chưa có dòng phân công LT. Lớp `23KTHH1` đã có Lớp trưởng thuộc lớp nhưng chưa khớp tài khoản hoạt động đã xác minh. 63 lớp còn lại có phân công LT nhưng sinh viên được phân công không thuộc tập đủ điều kiện của lớp đó trong kỳ. Cần đối chiếu lại học vụ, lớp và phân công của từng trường hợp trước khi cấp hoặc thay đổi tài khoản.

| Mã khoa quản lý | Số lớp | Tên lớp và mã lớp |
|---|---:|---|
| 101 | 10 | `21CDT1` (1012104), `21CKHK` (1012106), `21C1C` (1012108), `21C1D` (1012109), `21CDT2` (1012110), `21CDTCLC2` (1012111), `21HTCN` (1032105), `21HTCN2` (1032110), `21PFIEV1` (1232103), `24PFIEV1` (1232403) |
| 102 | 8 | `21T_DT` (1022102), `21TCLC_DT1` (1022103), `21T_DT2` (1022106), `21TCLC_DT2` (1022107), `21TCLC_DT3` (1022108), `21TCLC_DT4` (1022109), `23Renluyen_T` (1022113), `21PFIEV3` (1232106) |
| 106 | 11 | `21TCLC_KHDL` (1022105), `21TCLC_KHDL2` (1022111), `22T_KHDL` (1022206), `21DT1` (1062101), `21KTMT` (1062103), `21DT2` (1062104), `21DTCLC2` (1062105), `21DTCLC3` (1062106), `21KTMT2` (1062108), `21ECE` (1232101), `FAST_renluyen2` (1232105) |
| 103 | 5 | `21C4A` (1032102), `21KTOTO1` (1032106), `21KTOTO2` (1032107), `23RenLuyen_C4` (1032112), `23RenLuyen_N` (1042103) |
| 105 | 8 | `21D1` (1052103), `21TDH1` (1052105), `21TDHCLC1` (1052106), `21D2` (1052107), `21DCLC2` (1052108), `21TDH2` (1052111), `21TDHCLC2` (1052112), `24PFIEV2` (1232404) |
| 107 | 13 | `21H2` (1072102), `21KTHH1` (1072104), `21H5` (1072105), `21SH1` (1072106), `21SH2` (1072109), `21KTHH2` (1072110), `23Renluyen_Hoa` (1072118), `23KTHH1` (1072304), `21MT` (1172102), `21QLMT` (1172103), `23RenLuyen_MT` (1172105), `22MT` (1172201), `22QLMT` (1172202) |
| 110 | 4 | `21X3B` (1092106), `21VLXD2` (1092107), `21X1A` (1102102), `21X1B` (1102104) |
| 118 | 4 | `21KX` (1182102), `21KXCLC` (1182103), `21QLCN1` (1182104), `21QLCN2` (1182105) |
| 121 | 3 | `21KT` (1212102), `21KT2` (1212104), `23RenLuyen_KT` (1212105) |
