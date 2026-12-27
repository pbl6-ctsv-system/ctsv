# HB-PERF-01 đến 03 · Danh sách Học bổng

Mốc so sánh là `4d90ebf4`. Không đổi schema, dữ liệu lịch sử, quyền hay quy tắc xét. Có thể hoàn tác thay đổi ứng dụng bằng cách triển khai lại phiên bản trước. Khi gọi API đợt xét, truyền rõ `size` nếu cần số dòng khác mặc định.

## Bản đồ đường đọc

Đường dẫn tính từ `/api/ctsv/hoc-bong`. Ký hiệu D là `kkht/dot-xet/{id}`, L là `D/lan-xet/{run}`, T là `quan-ly/tai-tro`, S là `ca-nhan/tai-tro`. Quyền thực tế do backend kiểm tra. SV chỉ đọc phạm vi cá nhân hoặc dữ liệu được công bố. CV là Chuyên viên, PP là Phó phòng, PHT là Phó Hiệu trưởng.

| Màn hình và API | Đường đọc, lọc và tổng số | Phạm vi trình duyệt và điểm cần đo tiếp |
|---|---|---|
| CV · Đợt xét `kkht/dot-xet` | DotXetNhomService → DotXetRepository.danhSachHocKy. JPA dùng cùng điều kiện học kỳ cho COUNT và trang theo ID giảm dần | 10 dòng, thêm đọc học kỳ nếu chọn kỳ |
| CV · Quy tắc `kkht/phien-quy-tac`, biểu mẫu `quan-ly/bieu-mau` | QuyTacRepository, FormRepository. Lọc phiên định dạng hoặc loại trong DB, JPA giới hạn trang | Trang danh sách. Bộ chọn có thể ghép nhiều trang 100 phiên quy tắc, 50 biểu mẫu. PERF-13 |
| CV · Cấu hình `quan-ly/kkht/nhom-ctdt`, `kkht/pham-vi-nguon` | NhomCtdtService, PhamViNhomService đọc danh mục rồi cắt trang trong Java, tổng từ tập lọc | Có luồng gom danh mục nhiều trang để chọn CTĐT. PERF-06, 13 |
| CV · Quỹ `D/quy`, `quan-ly/kkht/nhom-ctdt/{id}/so-du` | QuyService.danhSach đọc quỹ từng nhóm, SoDuDauKyService.danhSach gọi docDaKhoa từng kỳ | Toàn bộ nhóm hoặc kỳ trong phạm vi. Nguy cơ N+1 theo nhóm và kỳ, PERF-16 |
| CV · Lịch sử `D/lan-xet`, kết quả `L/ket-qua` | LanXetRepository phân trang SQL. KetQuaService đọc danh sách ID xếp sẵn trong JSON, lọc tên/cảnh báo hoặc một số trạng thái theo lô 200, cắt trang Java, đọc dòng và lớp theo lô | 20 dòng và tóm tắt nhóm. Tìm kiếm có thể đọc hết các lô. PERF-04, 07 |
| CV · Trước họp `L/lua-chon-xuat`, `L/ban-xuat`, sau họp `L/hoi-dong` | BanXuatRepository, HoiDongRepository phân trang lịch sử. Hội đồng dùng thứ tự JSON cùng OFFSET. Một số thao tác dựng lại thứ tự từ kết quả | Trang hiện tại, thay đổi và ID đã chọn. Khi cần ID cụ thể, collectIds có thể đọc đến hết các trang. PERF-08, 09, 18 |
| CV, PP · `kkht/kiem-tra/moi-nhat`, lịch sử `kkht/kiem-tra` | KiemTraService → KiemTraRepository. Phân trang SQL theo điều kiện trạng thái, năm và phạm vi quyền, phân biệt vòng mới nhất với lịch sử | Chỉ dữ liệu của trang và chi tiết được mở. PERF-09 |
| CV, PP, PHT · `kkht` hoặc T + `/ky-bien-ban`, `/ky-danh-sach` | KyBienBanService.listFiltered và các lớp dùng chung đọc trang ID, sau đó source/load theo từng bản ghi | 20 tóm tắt theo quyền. Đo N+1 ở cả bốn danh sách, PERF-15 |
| SV · `kkht/ket-qua-cong-bo` | Danh sách công bố đã ký, đọc PDF theo yêu cầu riêng | Trang hiện tại, PDF được chọn |
| CV · `kkht/thong-ke` | ThongKeService duyệt các đợt trong bộ lọc, đọc lần xét và kết quả để tổng hợp | Dữ liệu biểu đồ và chi tiết tổng hợp. Đo số truy vấn theo số đợt, PERF-17 |
| CV, SV · T + `/nha-tai-tro`, T hoặc S + `/thong-bao` | NoticeRepository dùng điều kiện tìm kiếm và hiển thị theo quyền trước phân trang JPA | Trang danh sách hoặc thẻ, nội dung mở riêng. PERF-13 |
| SV · `S/ho-so`, CV · `T/ho-so` và bổ sung | ApplicationController, SupplementRepository. Giới hạn trang ở DB, chi tiết truy xuất các lần nộp, tệp và yêu cầu riêng | Một trang, lịch sử hồ sơ đang mở. Rà số lượt lấy metadata tệp, PERF-10, 14 |
| CV · `T/so-duyet`, tổng quan, tab và điểm | ReviewService → SupplementRepository hoặc ReviewRepository.select. COUNT cùng điều kiện trang, stageCounts nhóm theo trạng thái. Sắp điểm đọc toàn bộ khóa ứng viên rồi Foundation phân trang và lấy lại hồ sơ theo ID | Trang + đếm các tab. Tổng quan nhận số theo học bổng. Chưa loại danh sách khóa trung gian, PERF-10 |
| CV · `T/hoi-dong` | Đọc cả tập hồ sơ phiên để kiểm tra quyết định | CouncilPanel giữ các dòng và bản nháp, lọc rồi cắt 20 dòng tại trình duyệt. PERF-11, 12 |
| CV · `T/so-duyet/so-da-nhan`, `T/cong-bo/bao-cao`, SV · `S/ket-qua` | AwardLedgerRepository, PublicationRepository dùng OFFSET/FETCH và tổng riêng. PublicationRepository.own gọi get(id) khi ánh xạ mỗi dòng | Trang sổ, báo cáo có tổng theo bộ lọc, SV chỉ thấy kết quả của mình. N+1 tại own, PERF-14 |
| CV · Excel trước họp, cuối kỳ và thống kê | Các service xuất theo phạm vi được phép, không dùng số dòng đang hiển thị làm giới hạn | Nhận tệp. Đo heap, số lô đọc và thời gian ghi tệp riêng, PERF-18 |

Dữ liệu trang thường ở state của React cho đến khi thay trang hoặc tháo component. Bản nháp có thể giữ các ID hay dòng đã sửa qua nhiều trang. Một số thao tác lưu thông tin phục hồi trong sessionStorage, ví dụ lệnh Hội đồng HBTT. Không có cache mới dùng chung giữa người dùng. Các tập trung gian do Java tạo có thể được GC thu hồi sau khi hết tham chiếu. Danh sách trên dựa vào mã, chưa phải trace SQL của mỗi request.

## Hợp đồng và kiểm thử

- Chỉ số trang từ 0, tối đa `page × size = 100000`. Mặc định 10 đợt xét, 20 bản ghi thông thường, tối đa 100 với API chuẩn, 50 với biểu mẫu và hồ sơ HBTT. Giữ riêng giới hạn theo endpoint. Đổi lọc hoặc thứ tự quay về trang 0. Trang vượt cuối có danh sách rỗng và giữ tổng.
- Từ khóa rỗng hoặc toàn khoảng trắng bỏ điều kiện tìm. Tìm tên kết quả KKHT dùng KetQuaValidator.chuanHoaTen. HBTT tìm theo mã SV hoặc tên học bổng với tham số bind, theo collation SQL Server hiện có. Không giả định mọi cột đều tìm được không dấu.
- HBTT dùng cặp average hoặc conduct với asc hoặc desc. NULL luôn cuối, điểm bằng nhau dùng reference giảm dần. Không truyền biểu thức SQL từ client. Tổng từng tab áp dụng học bổng và từ khóa chung. Điều kiện tab chỉ thu hẹp danh sách tương ứng.
- Ví dụ dạng SQL đã rút gọn cho đợt xét có chọn kỳ. Bỏ cả điều kiện học kỳ tùy chọn ở hai câu khi xem tất cả.

```sql
SELECT id,hoc_ky_foundation_id,so_dot,ten_dot FROM dbo.kkht_dot_xet
WHERE hoc_ky_foundation_id IS NOT NULL AND hoc_ky_foundation_id = @semester
ORDER BY id DESC OFFSET @offset ROWS FETCH NEXT @size ROWS ONLY;
SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet
WHERE hoc_ky_foundation_id IS NOT NULL AND hoc_ky_foundation_id = @semester;
```

## Phép đo SQL độc lập trên TEST

Chạy từ gốc repo, dùng cổng hiện hành của DEV2022. Script giới hạn vào đúng DB TEST được chỉ định trong mã. Không dùng tài khoản ứng dụng, không ghi bảng nghiệp vụ. Phiên tự giải phóng bảng tạm khi đóng kết nối.

```powershell
foreach ($workers in 1,2) {
    .\tools\dev\hocbong\Measure-HbLists.ps1 -Port $port -Samples 10 -Workers $workers |
        Export-Csv "target/hb-perf-sql-$workers.csv" -NoTypeInformation
}
node --expose-gc tools/dev/hocbong/measure-council-lookups.mjs
```

Đợt xét có học kỳ Foundation trên TEST có 0 dòng. Dùng #hb gồm 6 cột, 6 kỳ giả, nhóm lệch, tên phổ biến và điểm NULL. Mỗi worker có kết nối riêng, chạy độc lập, không đồng bộ từng câu. 891 mẫu gồm 81 lượt đầu và 810 lượt tiếp theo. Mỗi mẫu có một lượt đi về, tính cả đọc hết kết quả qua SqlClient. Không xóa cache máy chủ. Lượt đầu không đảm bảo cache lạnh. Bảng ghi p50/p95 theo thứ hạng làm tròn lên, đơn vị ms, bỏ mẫu 0. Với 10 mẫu mỗi worker, p95 đơn luồng là mẫu lớn nhất.

| Thao tác | 1k, 1 worker | 10k, 1 | 30k, 1 | 1k, 2 | 10k, 2 | 30k, 2 |
|---|---:|---:|---:|---:|---:|---:|
| Trang đầu | 2.22/5.17 | 0.93/2.58 | 0.71/1.38 | 1.26/2.56 | 1.33/4.67 | 3.24/5.43 |
| Giữa | 0.80/2.86 | 1.92/3.23 | 3.33/8.14 | 1.76/6.33 | 3.08/5.12 | 8.36/16.83 |
| Cuối | 1.78/3.13 | 2.52/3.89 | 6.12/20.45 | 2.13/5.11 | 6.25/8.42 | 15.75/20.01 |
| Rỗng | 0.59/1.86 | 0.29/0.55 | 0.44/5.85 | 0.68/1.15 | 2.00/7.29 | 4.17/6.25 |
| Tìm tên | 1.01/1.88 | 0.92/1.76 | 3.10/15.68 | 2.13/5.15 | 1.90/3.26 | 4.05/23.69 |
| Xếp điểm | 2.39/6.22 | 6.17/7.93 | 19.86/44.31 | 3.11/8.64 | 12.01/17.40 | 22.44/47.36 |
| Chi tiết | 1.19/2.58 | 0.59/1.43 | 0.37/0.89 | 0.95/1.84 | 1.58/7.89 | 1.77/3.83 |
| Chọn theo nhóm | 2.45/3.69 | 1.79/2.84 | 1.67/4.78 | 3.57/6.49 | 5.04/11.76 | 3.32/5.41 |
| Đọc toàn tập | 5.98/20.09 | 62.57/90.61 | 162.25/191.04 | 9.44/22.32 | 91.65/118.05 | 169.55/248.53 |

Ở 30k dòng, một worker, trang đầu 20 dòng nhận 1.139 byte, đọc toàn tập nhận 1.455.570 byte. Phép đo cuối không tạo Excel. Chưa đo độ trễ HTTP thật, số truy vấn mỗi request, logical reads, CPU, khóa, execution plan và heap JVM. Khi có bộ dữ liệu tích hợp, đo lại cùng bộ lọc và vai trò, ghi số dòng, dung lượng, lỗi, p50/p95 và số mẫu theo endpoint. Không suy ra nguyên nhân timeout hoặc chọn index từ bảng tạm.

## Tra cứu trong bộ nhớ

Node 24.11.0, 20 dòng cuối, ID dạng chuỗi vượt 2^53, mọi dòng có điều chỉnh. Trung vị 5 lần sau 1 lượt làm nóng, gồm chi phí lập chỉ mục một lần và 30 lượt đọc cùng trang. Heap là chênh lệch heapUsed của lượt có thời gian trung vị, có thể bị ảnh hưởng bởi GC.

| Số ID | Trước (ms) | Sau (ms) | Heap trước → sau (byte) |
|---|---:|---:|---:|
| 1.000 | 9,72 | 0,16 | 137.600 → 198.544 |
| 10.000 | 100,16 | 1,53 | 137.600 → 1.673.248 |
| 30.000 | 188,17 | 4,25 | 59.544 → 3.246.192 |

Với 30.000 ID, 600 dòng tra cứu từng quét hai mảng, tổng cộng 35.988.600 lần đối chiếu phần tử trong kịch bản này. Nay lập Set và Map từ 60.000 phần tử rồi thực hiện 1.200 lần tra cứu. Đổi lựa chọn hoặc điều chỉnh sẽ lập lại chỉ mục. Đây là phép đo thuật toán, chưa tính render React. Cùng quy mô, một lượt đọc 20 dòng giảm từ 12,50 xuống 4,12 ms.

KetQuaService chỉ giữ hạng cho ID của trang, duyệt danh sách Đạt một lần theo từng nhóm. SponsoredAcademicReader lấy tập ID yêu cầu và loại dần ID đã nhận để phát hiện thiếu, trùng hoặc sai. CouncilPanel dùng lại Map bản nháp khi kiểm tra lý do. SubmittedAnswers gom tệp một lượt theo trường, giữ thứ tự và tệp của trường cũ. Các thay đổi này không loại bỏ chi phí đọc JSON hay thay thế phân trang ở SQL.
