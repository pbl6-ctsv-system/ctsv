Cập nhật18/12: số dư có thể quản lý riêng theo nhóm và học kỳ qua [chức năng số dư đầu kỳ](hoc-bong-opening-balances.md), độc lập khóa thành viên. Quy tắc NCTDT-08 bên dưới không thay đổi.

# Học bổng: nhóm CTĐT theo Khóa và Khoa — NCTDT-08

## Hành vi và nguồn

Cấu hình nhóm chọn **Khóa → Khoa → CTĐT**. Tạo/sửa đợt chọn **Khóa → Khoa → nhóm CTĐT đã cấu hình**, lưu toàn bộ thành viên của nhóm bằng `groupId` và `membershipRevision`. Bộ lọc quỹ dùng nhóm CTĐT. Các bộ lọc kỳ/trạng thái/tìm kiếm giữ chức năng hiện có.

Khoa của CTĐT lấy trực tiếp qua public `NhomCtdtDanhMucSource` từ `chuong_trinh_dao_tao.khoa_quan_ly_id`. Không suy Khoa qua Ngành quốc gia. Các CTĐT trong một nhóm phải cùng Khóa/Khoa và hợp lệ theo năm/kỳ bắt đầu; có thể khác hoặc không có Ngành quốc gia. CTĐT thiếu Khoa hoặc Khoa không còn hiện diện nguồn không được chọn mới. Thành viên cũ mất nguồn vẫn hiển thị để đối chiếu/gỡ nếu nhóm chưa khóa.

Nguồn đã có từ Đào tạo V10 (`Nganh.KhoaQLID`) và CTSV V107. NCTDT-08 chỉ thay đổi repo CTSV; không thêm bảng/API hoặc tổng hợp học phí ở Đào tạo.

`bat_dau_nguon` lấy từ `Nganh.BatDau`, là ngày ISO như `2024-08-21`. Lấy năm `2024` để so với `khoa_hoc.nam_tuyen_sinh_nguon`; vẫn đối chiếu kỳ bắt đầu hợp lệ. Java và trigger V108 dùng cùng quy tắc; chấp nhận năm bốn chữ số của contract cũ, từ chối ngày sai/thông tin mâu thuẫn. Không sửa dữ liệu nguồn để đổi ngày thành năm.

`bat_dau_nguon` lấy từ `Nganh.BatDau`, là ngày ISO như `2024-08-21`. Lấy năm `2024` để so với `khoa_hoc.nam_tuyen_sinh_nguon`; vẫn đối chiếu kỳ bắt đầu hợp lệ. Java và trigger V108 dùng cùng quy tắc; chấp nhận năm bốn chữ số của contract cũ, từ chối ngày sai/thông tin mâu thuẫn. Không sửa dữ liệu nguồn để đổi ngày thành năm.

## Delta API

Base nhóm: `/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt` (alias hiện có giữ quyền tương đương).

| Thao tác | Contract hiện hành |
|---|---|
| GET danh sách/`nguon` | `cohortId`, `facultyId`, `programmeId`; nguồn sửa thêm `groupId`, danh sách giữ tìm kiếm/phân trang. `nationalMajorId` không còn là query được nhận. |
| POST nhóm | Bảy field `name, cohortId, facultyId, programmeIds, semesterId, openingBalance, catalogRevision`; receipt theo actor + Idempotency-Key, namespace `hocbong:configured-group:create:2`. |
| POST payload cũ tám field | Giữ nguyên `nationalMajorId` để tính đúng hash `create:1`; chỉ replay receipt đã tồn tại. Không có receipt trả `409 CONTRACT_UPGRADE_REQUIRED`; khác nội dung trả `IDEMPOTENCY_KEY_REUSED`. |
| PUT `/{groupId}/thanh-vien` | `programmeIds, catalogRevision, facultyId`, cùng `If-Match`. Payload hai field cũ vẫn dùng được khi nhóm đã có Khoa. Nhóm cũ chưa xác định Khoa phải được người dùng chọn Khoa rõ ràng; Khoa đã gán không được chuyển. |
| GET nguồn phạm vi đợt | Lọc `cohortId, facultyId, programmeId`, giữ kỳ/round/tìm kiếm/phân trang. Lệnh đợt vẫn dùng group key, không nhận CTĐT lẻ. |

Lane JSON nhóm/đợt/quỹ/xét/xuất dùng `application/vnd.ctsv.hoc-bong.configured-groups-2+json`; máy chủ tiếp tục nhận phiên `configured-groups-1` và trả đúng media đã yêu cầu. Không nới Accept wildcard hoặc trộn header. `nationalMajorId/Code/Name` trong DTO là metadata lịch sử nullable. Sáu field metadata CTĐT giữ nguyên. Các API Council/review/documents và pipeline tiền `KKHT-GROUPS-FULL-3` không đổi phiên.

Pending create phía trình duyệt có namespace phiên2. Yêu cầu phiên1 giữ nguyên actor/key/payload để tra receipt. Chỉ sau lookup404 và thao tác rõ ràng của người dùng mới lưu bản cũ vào kho đối chiếu, bắt đầu lệnh mới với key mới; không tự bỏ Ngành rồi gửi lại key cũ.

## Migration và triển khai

**V108 — `V108__hoc_bong_faculty_programme_groups.sql`**:

- Thêm `hb_nhom_ctdt.don_vi_id` nullable/FK tới `don_vi`, index lọc theo Khóa/Khoa; cho phép `nganh_quoc_gia_id` NULL. Đây là Khoa của **nhóm**, khác cột Khoa đã có trên CTĐT từ V107.
- Backfill nhóm đang dùng từ Khoa duy nhất đã lưu trong snapshot phạm vi; nếu chưa có lịch sử, chỉ lấy nguồn khi mọi thành viên đều hiện diện và cùng một Khoa trực tiếp. Trường hợp thiếu/mâu thuẫn giữ NULL, không đoán từ Ngành. Nhóm đó chưa chọn cho phạm vi mới được; nhóm chưa khóa có thể sửa để gán Khoa rõ ràng.
- Trigger nhóm/thành viên/phạm vi kiểm Khoa trực tiếp, giữ applock, ownership, khóa thành viên, CAS/revision và metadata nguyên vẹn. Nhóm mới không cần Ngành; metadata Ngành của nhóm cũ được giữ.
- Hàm `fn_hb_programme_start_year` đọc năm từ ngày ISO/năm cũ; trigger không còn ép toàn bộ `bat_dau_nguon` thành số nguyên.
- Hàm `fn_hb_programme_start_year` đọc năm từ ngày ISO/năm cũ; trigger không còn ép toàn bộ `bat_dau_nguon` thành số nguyên.
- Không sửa V1–107, không gộp/chia nhóm, đổi ID/số dư, viết lại scope/result/export/Council/review JSON/hash/receipt. Backfill thay rowversion của nhóm; client phải tải ETag/catalog mới trước khi ghi.

Owner tự chạy migration DEV theo runbook hiện có sau khi bảo đảm không có worker/lệnh ghi đang chạy. Triển khai V108 trước application mới; dữ liệu Khoa CTĐT cần được đồng bộ qua nguồn V107 hiện có. Không dùng startup/application mới để tự migrate DEV thay owner. Dữ liệu CSV/DEV và tích hợp nguồn thật cần kiểm ở bước rollout, không suy từ fixture SQL hoặc browser STUB.

Current proof kiểm Khoa/presence trực tiếp trước các lệnh sau xét. Đổi Khoa nguồn làm proof hiện hành không còn hợp lệ; lịch sử vẫn giữ nguyên. Lookup CTĐT đã xét dùng identity CTĐT, không đòi metadata Ngành.

## Phạm vi kiểm

Test hành vi ở validator/service/MockMvc, SQL Server/JPA, nâng cấp bảo toàn lịch sử và browser STUB. SQL dùng DB test có guard instance/owner/marker/options; không dùng DB dev. Browser STUB không chứng minh tích hợp Auth/SYNC/DB/Cloudinary thật. Báo cáo thực chạy của lượt triển khai ghi trong bàn giao NCTDT-08; không lấy ghi chú PASS cũ làm kết quả vừa kiểm.

HPKX, Excel cuối Hội đồng, ký/công bố và nguồn đủ điều kiện tốt nghiệp thuộc các task kế tiếp.
