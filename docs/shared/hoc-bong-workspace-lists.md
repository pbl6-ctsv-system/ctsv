# Danh sách và tổng quan công việc Học bổng

Các bổ sung này giữ quyền, media type, lịch sử và transaction hiện hành. Không có migration.

## Đợt xét KKHT

`GET /api/ctsv/hoc-bong/quan-ly/kkht/dot-xet`, Accept
`application/vnd.ctsv.hocbong.groups-1+json`: `semesterId` nay tùy chọn;
`page`, `size` giữ validator và mặc định API hiện có (0/20).
Không gửi `semesterId` để xem các đợt có học kỳ Foundation trên toàn bộ học kỳ.
Sắp theo ID đợt giảm dần (thứ tự tạo), rồi phân trang tại database; count dùng cùng phạm vi.
Không sắp theo ngày mở đợt hoặc sắp lại một trang ở frontend.
DTO summary và các representation cũ giữ nguyên; không nhận query `number`.

Trang danh sách gửi `size=10`, mặc định không chọn kỳ khi chưa có ngữ cảnh điều hướng.
Chọn kỳ cũng giữ thứ tự mới nhất trước; xóa lọc về tất cả kỳ. Tạo mới vẫn cần kỳ được chọn rõ.
Deep link và ngữ cảnh đã nhớ tiếp tục hoạt động; nút quay về giữ bộ lọc/trang đã mở chi tiết.

## Kiểm tra kết quả KKHT

`GET /api/ctsv/hoc-bong/quan-ly/kkht/kiem-tra/moi-nhat`, Accept
`application/vnd.ctsv.hocbong.review-1+json`, thêm `academicYear` tùy chọn, dạng
`2026-2027` với hai năm liên tiếp. Giữ `state`, `page`, `size`.
Mỗi cặp đợt/lần xét lấy vòng gửi mới nhất trên mọi trạng thái trước khi lọc trạng thái/năm
và phân trang; cùng selection cho count. Các vòng cũ còn nguyên trong Lịch sử kiểm tra.

`review.display.academicYear` là metadata tùy chọn, lấy từ học kỳ Foundation qua public
reader; không tách năm từ tên đợt. Dữ liệu không có liên kết kỳ giữ ô “—” khi xem tất cả,
không tự đoán năm hoặc ghép vào một năm được lọc. Các API lịch sử/chi tiết hiện có không
bắt buộc trả trường mới. Quyền kiểm tra của PP không bị phụ thuộc quyền quản lý đợt.

## Tổng quan hồ sơ HBTT

`GET /api/ctsv/hoc-bong/quan-ly/tai-tro/so-duyet/tong-quan`, Accept
`application/vnd.ctsv.hocbong.sponsored-review-1+json`; quyền `hocbong.taitro.record.manage`.
Hai query `noticeId`, `academicYear` đều tùy chọn, độc lập; nếu cùng có thì áp dụng AND.
Query rỗng/sai định dạng/lặp hoặc ngoài whitelist bị từ chối sau kiểm quyền như các API cũ.
Năm học lấy từ thông báo HBTT, không dựa vào thời điểm nộp hồ sơ.

Contract/schema: [OpenAPI tổng quan](hoc-bong-sponsored-overview.openapi.json).
Response không chứa hồ sơ hoặc dữ liệu cá nhân:

```json
{
  "noticeId": null,
  "academicYear": "2026-2027",
  "stageCounts": {
    "ALL": 1, "CHUA_SO_DUYET": 1, "CAN_BO_SUNG": 0,
    "CAN_SO_DUYET_LAI": 0, "DU_HO_SO": 0, "DA_HEN": 0,
    "DA_DOI_CHIEU": 0, "CO_KET_QUA_DU_KIEN": 0, "DA_RUT": 0
  },
  "scholarships": [{"noticeId": "1", "stageCounts": {
    "ALL": 1, "CHUA_SO_DUYET": 1, "CAN_BO_SUNG": 0,
    "CAN_SO_DUYET_LAI": 0, "DU_HO_SO": 0, "DA_HEN": 0,
    "DA_DOI_CHIEU": 0, "CO_KET_QUA_DU_KIEN": 0, "DA_RUT": 0
  }}]
}
```

Một query tổng hợp toàn bộ tập phù hợp theo classifier tiến độ đã dùng ở danh sách sơ duyệt.
Tổng mỗi trạng thái bằng tổng theo học bổng; ALL bằng tổng tám trạng thái. Không lấy số đếm
từ trang hồ sơ đầu tiên. Danh mục học bổng dùng public catalogue chỉ đọc đã có, kể cả tin ẩn/hết hạn.

Trang vào ban đầu hiển thị thẻ công việc, không có bảng SV. Nút đi nhanh mở workflow ở
bước Hồ sơ và sơ duyệt, đúng tab tiến độ. Khi nhiều học bổng có hồ sơ cùng trạng thái,
hiện modal chọn học bổng trước. Hai bộ lọc không ép chọn theo thứ tự và không xóa lẫn nhau;
kết hợp khác năm cho kết quả rỗng, có hướng dẫn đổi/xóa lọc. Chưa có thẻ thống kê theo thời gian.

## Giao diện và kiểm chứng

Thống kê KKHT mặc định chỉ hiện Năm học/Học kỳ/Đợt xét; bốn lọc còn lại thu gọn,
giữ giá trị và đếm số lọc đang áp dụng. Đợt xét giới hạn 320px; biểu đồ dùng ba cột khi đủ rộng,
hai cột ở cỡ vừa và một cột trên di động, giữ dữ liệu/giá trị chính xác và bảng truy cập hỗ trợ.

Các tab Học bổng opt in `HocBongTabs` dùng Shared `EditorialTabs` với indicator tùy chọn;
consumer module khác không tự bật hiệu ứng. Indicator đo hình học hiển thị, quy đổi zoom,
chỉ animate transform, dùng token 180ms, và chuyển tức thời khi reduced motion.
Filter trạng thái ký HBTT chỉ giữ các trạng thái chính; các trạng thái trung gian vẫn được
hiển thị trong tiến trình và không đổi logic ký. Thẻ thông báo SV xếp lưới theo chiều rộng khả dụng.

Kiểm query/HTTP bằng mocks không thay phép kiểm SQL Server thật. Lượt UI/API này không mở DB,
không migrate/seed, không gọi CA/Cloudinary thật hoặc restart DEV.

Các control cùng hàng trong bộ lọc dùng chiều cao 44px, cùng căn đáy; ô tìm kiếm ghép icon có viền ngoài cùng kích thước. Hẹp thì xuống hàng, không cắt nội dung để ép vừa.

Modal Tạo nhóm CTĐT tối đa600px, ô số dư phủ cột và dùng cỡ chữ cùng form; số âm và phần thập phân vẫn theo MoneyInput hiện hành.
