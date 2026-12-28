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

## HB-PERF-04

**V142 lưu hai cột trên dbo.kkht_ket_qua_xet cho lần xét mới.** Hạng Đạt là khóa số trong `eligibleResultIds` cộng 1, tính lại từ 1 cho từng nhóm. Vị trí hiển thị ở danh sách đầy đủ thuộc `resultIds`. Không JOIN chéo hai mảng, không dùng vị trí sau lọc làm hạng. Khi đọc, backend kiểm tra phiên đã hoàn tất, generation, hash, nhóm, ID, số lượng và quan hệ giữa hai mảng. Mỗi lần kiểm tra dùng tập ID tạm trong JVM để phát hiện trùng. Dữ liệu sai bị từ chối.

Danh sách phiên Hội đồng đọc trực tiếp mảng Đạt trong SQL, sắp theo khóa số nhóm và khóa số trong nhóm. Không dựng lại danh sách cặp ID và hạng trong Java. COUNT_BIG OVER trả tổng của cùng bộ lọc. Chỉ truy vấn COUNT riêng khi trang sau rỗng. Lớp vẫn được lấy theo lô. Đường đọc kết quả tự động ở KetQuaService vẫn cắt trang trong Java, chuyển xuống SQL thuộc HB-PERF-07.

### Đo so sánh trên TEST

Chạy `./tools/dev/hocbong/Measure-HbRanking.ps1 -Port $port -Samples 20` trên DEV2022 khi không chạy Maven. Script chỉ ghi bảng tạm theo phiên. Có 567 mẫu cho 3 quy mô, 3 kịch bản và 3 cách đọc. Bỏ lượt đầu mỗi tổ hợp, còn 20 lượt mỗi ô. Số liệu p50/p95 theo thứ hạng làm tròn lên, đơn vị ms. Đo cùng phép JOIN với dữ liệu giả, đếm theo cửa sổ và đọc 20 dòng. Không bao gồm HTTP, kiểm hash, dựng JSON trong Java hay chi phí truyền tham số của cách cũ. Cột JSON phẳng mô phỏng cấu trúc cũ, không đo nguyên API cũ.

| Số SV | Trang | JSON phẳng | OPENJSON gốc | Bảng có chỉ mục |
|---:|---|---:|---:|---:|
| 1000 | Đầu | 7.75/10.17 | 7.52/9.11 | 4.59/5.86 |
| 1000 | Cuối | 8.75/11.06 | 6.99/9.01 | 4.12/5.72 |
| 1000 | Có cảnh báo | 5.18/6.71 | 4.38/5.69 | 2.33/3.66 |
| 10000 | Đầu | 75.43/84.08 | 53.88/66.72 | 37.00/46.08 |
| 10000 | Cuối | 82.97/93.73 | 55.90/67.00 | 31.53/38.71 |
| 10000 | Có cảnh báo | 42.26/67.89 | 25.23/30.49 | 8.61/11.36 |
| 30000 | Đầu | 227.10/244.34 | 174.78/195.62 | 102.53/126.68 |
| 30000 | Cuối | 229.99/250.12 | 138.98/169.80 | 91.70/104.67 |
| 30000 | Có cảnh báo | 131.36/140.98 | 79.42/84.68 | 19.28/24.06 |

Đối chiếu hai chiều toàn bộ ID, nhóm, vị trí, hạng, số lượng và tổng tiền, bao gồm ID vượt 2^53, nhóm trống danh sách Đạt và số tiền chưa xác định. Tại 30.000 dòng có 14.400 dòng Đạt. Bảng có chỉ mục nhận thứ tự từ dữ liệu đã biết lúc ghi. Chi phí chèn một lần trên bảng tạm tại quy mô này là 179.085 ms, chưa gồm ghi log bền vững, khóa hay chi phí duy trì dữ liệu thực. Không dùng con số này để ước lượng thời gian nâng cấp.

Đây là phép đo mô phỏng trên bảng tạm, chưa đo API sau V142. TEST chưa có lần xét hoàn tất. Kết quả lịch sử dùng JSON đã xác minh, không cập nhật lại dòng cũ. Phiên mới ghi một lệnh UPDATE theo lô trong giao dịch hoàn tất, trước khi công bố generation. Hai chỉ mục duy nhất theo lần xét, generation, khóa, nhóm và từng cột thứ tự loại bỏ vị trí trùng. Trigger chỉ cho ghi hai cột một lần trong giai đoạn publishing. JSON và hash giữ nguyên.

Danh sách Hội đồng dùng thu_hang. Kết quả tự động khi không tìm theo tên dùng phân trang SQL dựa trên thu_tu_hien_thi hoặc thu_hang. Kiểm toàn vẹn vẫn đọc manifest. HB-PERF-07 tiếp tục với tìm tên chuẩn hóa và đường đọc lịch sử. Cần áp V142 trước khi chạy backend mới. Đã thử DDL trên TEST trong giao dịch và xác minh rollback, thử UPDATE trên bảng tạm. Còn kiểm thử tích hợp toàn luồng ghi với trigger thực.

## HB-PERF-05

Đã chọn [V143](../../../src/main/resources/db/migration/V143__hoc_bong_list_indexes.sql) gồm ix_hbtt_ledger_confirmed_time theo thời gian và mở rộng ux_kkht_result_position. Đã chạy SQL V142 và V143 trong cùng giao dịch trên TEST, kiểm tra chỉ mục và xác minh rollback. 336 kiểm thử backend đạt. Chưa chạy Flyway hoặc worker tích hợp với dữ liệu nghiệp vụ.

Chạy `./tools/dev/hocbong/Measure-HbIndexes.ps1 -Port <cổng DEV2022> -Samples 5` với tài khoản có SHOWPLAN trên TEST. Script giới hạn DB và instance, chỉ dùng bảng tạm theo phiên. Không áp V142 vào TEST. Ba bảng thu gọn, mỗi bảng 30.000 dòng giả, 100 thông báo hoặc nhóm, năm học phân bố đều trong 5 năm. Mỗi trang 20 dòng. Đo sau một lần làm nóng, lấy trung vị 5 lần từ máy khách, thu actual execution plan riêng qua STATISTICS XML. Kiểm thứ tự ID hoặc số đếm giữa các biến thể. Không ghi dữ liệu sinh viên vào log.

### Kết quả trên TEST

Mỗi ô ghi số lượt đọc logic / trung vị ms. Cột thử nghiệm thay index vị trí bằng cùng khóa có INCLUDE cho KKHT, thêm index theo thông báo cho hồ sơ và thêm index theo năm cho sổ. Cột cuối thay index theo năm bằng index theo thời gian. Không có Sort tràn tempdb trong các kế hoạch đã đo.

| Truy vấn | Ban đầu | Thử nghiệm | Theo thời gian |
|---|---:|---:|---:|
| KKHT trang cuối | 314 / 20,835 | 243 / 6,520 | — |
| KKHT đếm Đạt theo trạng thái | 314 / 7,546 | 243 / 6,635 | — |
| KKHT nhóm Đạt lọc trạng thái, bỏ 100 | 314 / 6,018 | 7 / 0,853 | — |
| KKHT nhóm Đạt lọc theo hạng, bỏ 100 | 3 / 0,574 | 3 / 0,876 | — |
| Hồ sơ theo thông báo trang đầu | 26 / 2,630 | 26 / 1,348 | — |
| Hồ sơ bỏ 280, đầy đủ | 345 / 4,873 | 345 / 4,868 | — |
| Hồ sơ bỏ 280, chỉ ID | 3 / 1,117 | 3 / 0,533 | — |
| Hồ sơ COUNT / tìm chứa chuỗi | 3 / 1,163 và 344 / 6,440 | 3 / 0,445 và 344 / 5,149 | — |
| Sổ trang đầu mọi năm | 416 / 28,266 | 416 / 28,226 | 34 / 0,878 |
| Sổ trang đầu một năm | 416 / 15,141 | 34 / 0,786 | 34 / 1,095 |
| Sổ bỏ 5.980, đầy đủ | 416 / 17,497 | 416 / 16,678 | 416 / 15,288 |
| Sổ bỏ 5.980, chỉ ID | 416 / 13,738 | 38 / 2,317 | 177 / 5,978 |
| Sổ COUNT theo năm | 416 / 9,881 | 38 / 2,031 | 177 / 5,939 |
| Sổ tìm chứa chuỗi | 416 / 23,576 | 416 / 22,684 | 416 / 22,580 |
| Sổ theo MSSV và năm | 5 / 1,100 | 5 / 1,395 | 5 / 0,948 |

### Chi phí và quyết định

- **06**. Giữ ix_hb_group_faculty_filter (khóa, đơn vị, đã xóa, ID) và ix_hb_group_members (nhóm, CTĐT). Đo thêm hướng lọc CTĐT trước sau khi viết EXISTS.
- **07–09**. Giữ ix_hb_result_configured_group (lần, generation, nhóm, ID), ix_hb_result_student_period (kỳ, sinh viên, lần, generation), uq_hb_council_result (phiên, kết quả). V142 đảm bảo dòng có hạng chính là dòng Đạt đã ghi vị trí. Dùng thu_hang IS NOT NULL khi lọc Đạt để dùng ux_kkht_result_rank và bỏ Sort. Thử INCLUDE(thu_hang,trang_thai) vào ux_kkht_result_position, giữ khóa, tính duy nhất và điều kiện cũ. Loại Sort trang sâu, tăng 416 KiB và thời gian chèn 3.000 dòng từ 63,949 lên 68,469 ms.
- **10–12**. Giữ ix_hbtt_application_own (sinh viên, ID giảm), các khóa duy nhất theo thông báo + MSSV hoặc sinh viên và uq_hbtt_council_application (phiên, hồ sơ). Không đề xuất thêm (thông báo, ID giảm). Tăng 672 KiB, ghi 52,358 → 85,420 ms. Đo tiếp phương án chọn ID rồi lấy chi tiết theo lô, gồm phân loại tiến độ, liên kết học vụ và sắp xếp điểm.
- **13–14**. Giữ ix_hbtt_notice_visibility, uq_hbtt_publication_notice, ix_hbtt_ledger_student_year (MSSV, năm, thời gian ghi, ID). Thử index sổ lọc DA_XAC_NHAN theo (năm, thời gian ghi giảm, ID giảm) kèm thời gian xác nhận hoặc (thời gian ghi giảm, ID giảm) kèm năm và thời gian xác nhận. Mỗi cách tăng 1.416 KiB. Ghi 3.000 dòng từ 28,436 lên 55,561 hoặc 51,023 ms. Ưu tiên cách thứ hai cho trang đầu mặc định. Cả hai vẫn Sort khi đọc đầy đủ trang sâu. CHARINDEX không hưởng lợi. Xác minh lại với tham số JDBC và dữ liệu phân bố lệch.
- **15–18**. Đối chiếu ix_hb_document_run (đợt, lần, ID giảm), uq_hbtt_document_revision (phiên, loại), uq_hb_fund_configured_group (kỳ, nhóm) và các khóa phiên Hội đồng. Đo lại sau khi ghép truy vấn phân quyền, quỹ, thống kê và xuất theo lô. Không thêm chỉ mục dựa riêng trên tên cột.

Giới hạn đo gồm bảng thu gọn, chỉ mục mô phỏng, thứ tự chạy cố định, chèn theo lô rồi rollback sau khi đo đọc. Chưa đo chi phí UPDATE hoàn tất, tranh chấp, hoạt động HTTP hoặc các JOIN đầy đủ. Thời gian chỉ lấy ID chưa tính truy vấn lấy chi tiết. Dữ liệu tạm không thay thế kế hoạch thực thi câu SQL cuối ở từng task.

## HB-PERF-06-09

Không có DDL mới. Bản backend này cần schema từ V142. V143 bổ sung chỉ mục. Không áp dụng hai migration trên DEV trong đợt kiểm tra này.

- **06** SQL đếm và phân trang ID nhóm trước khi tải thành viên, số dư và nhãn theo lô. GET `/kkht/pham-vi-nguon` nhận thêm `groupIds` gồm tối đa 100 ID khác nhau, phân cách bằng dấu phẩy. Bộ chọn tải lại nhóm đã chọn theo lô và các trang của cặp khóa, khoa đang xem. Mã phiên danh mục đổi sang v3, cần làm mới biểu mẫu đang mở trước khi lưu. SQL vẫn đọc dữ liệu nguồn để tính mã phiên. Tìm tự do theo nhãn trong phạm vi và kiểm tra khi ghi vẫn cần danh mục đầy đủ.
- **07** Kết quả dùng bộ lọc chung cho đếm và lấy trang, gồm tên, nhóm, trạng thái và cảnh báo. SQL đọc thứ tự từ cột hoặc mở JSON lịch sử. Chỉ lấy thông tin hiển thị và lớp cho trang hiện tại. Vẫn kiểm tra manifest của lần xét.
- **08** GET `/kkht/dot-xet/{roundId}/lan-xet/{runId}/hoi-dong/ma-ket-qua` dùng quyền đọc Hội đồng. Truyền `throughId` để lấy đến mốc trong nhóm, hoặc `revisionId` để lấy các dòng cấp của phiên. Bỏ cả hai để lấy mọi ID đủ điều kiện. Phản hồi gồm resultHash, revisionId, throughId và resultIds. Số ID trả về tăng theo lựa chọn. Backend đọc tiền theo lô và kiểm tra lại trước khi ghi.
- **09** Lịch sử Hội đồng tổng hợp theo phiên và nhóm tại SQL. Tra năm học theo lô. Giữ vòng gửi mới nhất trước khi lọc trạng thái. Xem trước và lưu Hội đồng vẫn cần tính trên đầy đủ sinh viên liên quan.

Đã kiểm tra truy vấn đọc trên TEST và trường hợp giả bằng bảng tạm, gồm danh mục rỗng, tên tiếng Việt, ký tự đại diện, thứ tự cũ và mới. Chưa chạy toàn luồng ghi, gửi lại, xác nhận hay đo HTTP trên dữ liệu nghiệp vụ đại diện. Cần kiểm tra thêm số câu SQL thực qua ORM, heap và thời gian trang sâu trước khi đánh giá hiệu năng toàn hệ thống.

## HB-PERF-10-13

Không có migration mới. Triển khai backend và frontend cùng nhau. Mã phiên đối chiếu Hội đồng HBTT dùng dấu phiên gọn hơn. Hãy lưu thay đổi đang soạn trước khi nâng cấp và mở lại màn hình sau khi cập nhật. Yêu cầu cũ chưa biết kết quả vẫn tra cứu theo khóa lệnh.

### Hồ sơ và điểm

- Mỗi trang tối đa 50 hồ sơ. Đọc ảnh chụp lớp, khoa của lần nộp mới nhất bằng một truy vấn theo tập ID thay cho một lần đọc toàn bộ lần nộp trên mỗi dòng. Dùng số đếm tiến độ cho tổng phân trang thường. Trang lọc trạng thái không chạy truy vấn đếm riêng.
- Khi sắp xếp điểm trên tất cả trạng thái, chỉ đọc ID hồ sơ, ID sinh viên và thời điểm nộp từ bảng hồ sơ, bỏ các phép nối tính tiến độ khỏi truy vấn ứng viên. Foundation vẫn nhận toàn bộ ứng viên phù hợp để xác định học kỳ theo ngày Việt Nam và sắp xếp toàn tập. Không sửa Foundation. Bộ nhớ cho tập ứng viên và JSON vẫn tăng tuyến tính theo số hồ sơ.
- Thử riêng SQL sắp xếp ĐTB trên TEST với JSON tạo tại SQL, cùng ngày nộp, mã sinh viên giả không có điểm. Hai lượt 20 ứng viên mất 68 và 53 ms, 10.000 ứng viên mất 1.256 và 562 ms, đều trả 20 dòng. Số liệu gồm tạo JSON trong SQL và đọc kết quả, chưa gồm tạo danh sách Java, truyền JSON từ backend hay HTTP. Chưa đủ căn cứ để kết luận mức cải thiện thực tế.

### Hội đồng HBTT

- Dưới `/api/ctsv/hoc-bong/quan-ly/tai-tro/hoi-dong/{noticeId}`, GET `/tong-quan` chỉ lấy thông tin học bổng và phiên mới nhất cho các bước ngoài Hội đồng. GET `/trang` nhận page, size, q, decision, provisional, sort, direction và beforeMeeting. Giữ quyền quản lý kết quả và kiểm tra vai trò chuyên viên. Trang trả thông tin phiên, lịch sử phiên, số lượng và tổng tiền toàn danh sách, số dòng khớp và tối đa 50 dòng. Giao diện yêu cầu 20 dòng. SQL tính tổng trên toàn tập và ưu tiên ID hồ sơ tăng dần khi bằng giá trị sắp xếp.
- Trước chốt, dùng lần nộp và dự kiến mới nhất. Sau chốt, dùng bản nộp và dự kiến được kết quả cuối tham chiếu. Dấu phiên vẫn cần quét phiên bản dòng liên quan tại SQL. Bảng tạm TEST 53 hồ sơ kiểm tra tìm Nguyen khớp Nguyễn, có bản dự kiến mới hơn và một yêu cầu bổ sung. Dữ liệu dự kiến có 52 dòng Cấp, trang thứ hai có 20. Phiên cố định có 27 dòng Cấp, trang thứ hai có 7.
- Trình duyệt giữ thay đổi theo ID kèm phiên gốc. Lọc và sắp xếp trên dữ liệu đã lưu. Khi lưu hoặc xác nhận, đọc lại toàn bộ danh sách để đối chiếu ETag và tìm dòng thiếu lý do, kể cả ngoài trang. Giữ hợp đồng lưu đủ danh sách, tối đa 10.000 quyết định, và phục hồi yêu cầu qua sessionStorage. Backend kiểm tra và tính lại, sau đó ghi cả tập bằng INSERT SELECT từ OPENJSON trong giao dịch cũ. Đã kiểm tra phép chiếu OPENJSON với ID và tiền lớn cùng lý do tiếng Việt. Chưa chạy lệnh ghi với trigger thật hoặc kiểm thử trình duyệt khi mất kết nối.

### Danh mục

- Tổng quan tải 50 học bổng mỗi trang, hỗ trợ academicYear độc lập, giữ lựa chọn ngoài trang. Kết quả tổng quan kèm tên và năm cho các học bổng có hồ sơ. Danh mục nhà tài trợ, biểu mẫu đã có cơ chế tải thêm.
- Bộ chọn nhóm theo khóa và khoa, bộ chọn phiên quy tắc tải thêm từng 100 dòng. Nhóm đã lưu đọc theo lô ID riêng. Phiên đã chọn được đọc trực tiếp khi ngoài trang. Biểu mẫu trống có thể đọc thêm trang cuối để tìm phiên mặc định số 1. Giữ đường đọc đầy đủ khi đối chiếu lệnh tạo quy tắc chưa rõ kết quả và ở màn hình phạm vi cũ cần kiểm tra danh sách đầy đủ. Chưa kiểm thử thủ công trên dữ liệu nhiều trang qua trình duyệt.

## HB-PERF-14 — Kết quả cá nhân, sổ và minh chứng HBTT

- Kết quả cá nhân dùng hai lệnh JDBC cho tổng số dòng và dữ liệu trang. Phân trang theo ID công bố giảm dần trước khi tính tổng theo MSSV, năm học. Cùng một mốc thời gian cho cả trang. Giữ liên kết PDF đã ký của lần công bố và đối chiếu sinh viên, hồ sơ, thông báo. Sổ đọc cột tường minh. Báo cáo và sổ vẫn phân trang tại SQL Server.
- Kiểm thử JDBC với 1, 20, 50 dòng cho thấy số lệnh của `own` luôn là 2. Trên SQL Server TEST, bảng tạm 53 dòng cho ba sinh viên trả 52 (20 + 20 + 12), 1 và 0. Tổng năm 5.175 sau điều chỉnh -25, loại khoản chưa xác nhận và xác nhận sau thời điểm đọc.
- Lịch sử chỉ lấy 4 cột. Ở kiểm thử JDBC với 1, 20, 50 dòng, mỗi truy vấn lịch sử, liên kết chủ hồ sơ và metadata tệp chạy một lần. Đây là số lệnh của ba phương thức riêng. Còn kiểm tra quyền, tham chiếu văn bản theo lô và các truy vấn hồ sơ khi gọi API. Đã kiểm tra ba SELECT trên schema TEST với ID trống. Kiểm thử từ chối cả lô nếu thiếu liên kết hoặc có tệp bị từ chối. Nội dung PDF chỉ đọc theo thao tác riêng.
- Sinh viên mở từ danh sách dùng phản hồi bổ sung và lịch sử đã chứa chi tiết. Vẫn đọc lại khi cần phục hồi thao tác, thay đổi phiên bản hoặc sau khi ghi. Khi xem trạng thái công bố, vẫn kiểm tra toàn bộ kết quả nguồn để giữ điều kiện hợp lệ trước khi cho phép công bố. Giữ các khóa ghi sổ. Chưa đo độ trễ HTTP hay thử trên kho PDF thật.

## HB-PERF-15 đến 18

Không cần migration. Các phép thử SQL dưới đây dùng DB TEST với dữ liệu giả trong bảng tạm hoặc truy vấn đọc không trả dòng. Không dùng số liệu này để dự đoán độ trễ HTTP.

- **15 · Danh sách ký.** Kiểm thử bốn danh sách KKHT và HBTT với trang 50 dòng, kiểm tra lời gọi theo lô. Chỉ đọc dữ liệu tóm tắt và trạng thái các bước. Không gọi CA hoặc lấy nội dung PDF.
- **16 · Quỹ.** Đọc học kỳ theo lô qua Foundation. Gom tối đa 200 nhóm một lô và giữ thứ tự khóa ổn định. Dùng lại dữ liệu đã đọc của lần xét để đối chiếu quỹ. Giảm số lần gọi SQL từ Java, vẫn khóa từng khóa nghiệp vụ trên máy chủ. Danh sách bỏ qua hiển thị 20 dòng mỗi trang ở trình duyệt, phản hồi còn đủ danh sách. Chưa thử tranh chấp khóa thực.
- **17 · Thống kê.** Tổng hợp theo lô 20 lần xét và 200 nhóm. Giữ tập sinh viên phân biệt qua các lô. Với 41 nhóm giả trên SQL Server, thu được 20, 20 và 1 dòng. Kiểm tra tiền cấp giảm dần, số dư và số người nhận tăng dần. Lọc một trong hai CTĐT làm thay đổi tiền cấp theo bộ lọc và giữ nguyên tiền cấp toàn nhóm. Lần đầu vẫn cần tính tổng trên toàn phạm vi.
- **18 · Excel.** HBTT đọc tiếp sau ID cuối mỗi lô theo cùng phiên Hội đồng. Kiểm thử với kho dữ liệu mô phỏng đọc 401 dòng qua 3 lô, mở lại workbook và đối chiếu MSSV. KKHT tra tên chương trình qua bản đồ theo nhóm. Nén tệp tạm, vẫn giữ mảng byte của tệp cuối trong bộ nhớ. Chưa đo đỉnh heap, dung lượng tệp tạm hoặc tải đồng thời.

## HB-PERF-19 đến 21 · Kiểm tra lại

### Tìm kiếm và bộ nhớ

- Chờ 300 ms sau khi nhập và sau khi kết thúc bộ gõ. Hủy bộ hẹn giờ khi thay từ khóa, rời màn hình hoặc tạm dừng. Các lượt đọc danh sách dùng AbortController. Không dùng bộ hẹn giờ tìm kiếm cho thao tác ghi, ký hoặc chuyển trang. Tại trang thông báo, trước đây gõ từ khóa khi ở trang sau có thể gọi trang 0 với từ khóa cũ rồi gọi lại với từ mới. Nay hai giá trị được cập nhật cùng lúc.
- Hội đồng KKHT giữ dòng đang xem và bản gốc của các dòng điều chỉnh. Chỉ lưu các bản gốc cần thiết khi đổi màn hình, giữ ID đánh dấu và lựa chọn. Dùng Set để xét đánh dấu. Trước họp chỉ giữ bộ ID đến điểm cắt gần nhất. Không thêm cache hồ sơ theo tài khoản. Các thao tác tải tệp hiện có lịch thu hồi URL, chưa đo thời gian thu hồi bằng trình duyệt.
- Chạy `node --expose-gc tools/dev/hocbong/measure-council-pages.mjs` trên Node hỗ trợ TypeScript. Mỗi trang 20 dòng giả, một chỉnh sửa trên trang đầu, trung vị năm lần đo sau GC. Đây là heap của mô hình Map trong Node, không bao gồm DOM, React hay trình xem PDF.

| Trang đã đọc | Số dòng cũ → mới | Heap cũ → mới (byte) |
|---:|---:|---:|
| 50 | 1.000 → 21 | 165.208 → 5.088 |
| 500 | 10.000 → 21 | 1.819.008 → 4.864 |
| 1.500 | 30.000 → 21 | 5.157.336 → 4.856 |

### SQL Server TEST

Lặp lại Measure-HbLists như HB-PERF-01, 891 mẫu, bỏ lượt 0. Mỗi ô ghi p50/p95 (ms). Các cột cuối đối chiếu hai lượt chạy cùng script với 30.000 dòng. SQL giả lập không đi qua API. Chênh lệch giữa hai lượt có thể do tải máy và cache, không dùng để quy mức tăng tốc cho thay đổi mã.

| Kịch bản | 1k × 1 | 10k × 1 | 30k × 1 cũ → mới | 1k × 2 | 10k × 2 | 30k × 2 cũ → mới |
|---|---:|---:|---:|---:|---:|---:|
| Trang đầu | 0.42/1.08 | 0.49/1.25 | 0.71/1.38 → 0.50/0.78 | 0.74/1.45 | 0.85/1.63 | 3.24/5.43 → 0.56/0.77 |
| Giữa | 0.65/1.41 | 1.77/2.56 | 3.33/8.14 → 3.86/4.56 | 0.89/1.66 | 2.19/4.63 | 8.36/16.83 → 5.16/6.98 |
| Cuối | 1.06/1.52 | 3.86/15.30 | 6.12/20.45 → 7.07/7.59 | 0.91/1.16 | 2.96/4.49 | 15.75/20.01 → 10.36/13.29 |
| Rỗng | 0.39/1.06 | 0.52/1.98 | 0.44/5.85 → 0.37/0.59 | 0.45/0.67 | 0.37/0.79 | 4.17/6.25 → 0.41/0.69 |
| Tìm tên | 0.90/1.77 | 0.87/1.68 | 3.10/15.68 → 0.80/1.82 | 0.63/0.88 | 0.78/1.02 | 4.05/23.69 → 0.73/1.14 |
| Xếp điểm | 1.58/2.01 | 7.30/8.57 | 19.86/44.31 → 19.66/22.96 | 1.58/2.21 | 6.57/7.20 | 22.44/47.36 → 21.56/29.51 |
| Chi tiết | 0.44/0.86 | 0.47/0.93 | 0.37/0.89 → 0.26/0.52 | 0.36/0.69 | 0.40/1.94 | 1.77/3.83 → 0.40/0.69 |
| Chọn theo nhóm | 1.73/3.43 | 1.68/2.77 | 1.67/4.78 → 1.17/2.50 | 1.70/2.75 | 1.80/2.43 | 3.32/5.41 → 1.49/2.09 |
| Đọc toàn tập | 7.86/9.55 | 53.37/83.79 | 162.25/191.04 → 150.15/161.42 | 8.56/16.23 | 58.26/73.22 | 169.55/248.53 → 148.90/224.03 |

### Đối chiếu theo đường xử lý

| Thao tác | Trước | Sau | Bằng chứng |
|---|---|---|---|
| Đọc kết quả cá nhân HBTT | Tra theo bản công bố | 2 câu cho tổng và trang 1, 20 hoặc 50 dòng | JDBC giả lập, xem mục 14 |
| Bốn danh sách ký | Tra bước ký từng hồ sơ | Tra theo lô ID trên một trang | Kiểm thử mục 15 |
| Ghi sổ khi công bố HBTT | 401 lần gọi update cho 401 người được cấp | 3 lần gọi batchUpdate gồm 200, 200, 1 dòng | JDBC giả lập, loại dòng không cấp, giữ ngày Việt Nam và khóa nguồn |
| Xuất Excel HBTT | Nạp đủ dữ liệu nguồn | 3 lô cho 401 dòng | Workbook thực, nguồn giả lập, mục 18 |

Số lần gọi JDBC theo lô không đồng nghĩa số câu INSERT thực tại SQL Server. Giữ nguyên giao dịch công bố và khóa sổ. Các vòng ghi JPA, tác vụ worker, bước ký theo thứ tự và kiểm tra nguồn khi ghi cần đo riêng với driver và trigger thật. Chưa có phép đo HTTP theo từng API, tải đồng thời qua ứng dụng, heap trình duyệt qua nhiều lần mở modal, đổi tài khoản trên mạng chậm hoặc tích hợp CA và kho PDF thật. Chưa kết luận mọi đường truy vấn đã hết N+1.
