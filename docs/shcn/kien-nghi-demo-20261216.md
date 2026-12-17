# Bộ dữ liệu DEMO tổng hợp kiến nghị cho Chuyên viên — 16/12/2026

Owner yêu cầu seed đầy đủ để thử tổng hợp/phân loại kiến nghị. Đã tạo fixture riêng trên **DEV2022/ctsv_dev**, FE `https://127.0.0.1:5173`, BE8443. Không chỉnh báo cáo 8/đợt 68 đã ký hoặc ba cờ kiến nghị cũ.

## Mở để thử

Đăng nhập **`dev.chuyenvien`**, mật khẩu hiện tại không đổi. [Mở đợt DEMO 10069](https://127.0.0.1:5173/shcn/kien-nghi?dotId=10069), tên **DEV DEMO - Tổng hợp kiến nghị - 16/12/2026 (mô phỏng)**, chọn tab **Tổng hợp & Phân loại kiến nghị**. Đợt 68 cũ vẫn giữ nguyên và không phải fixture mới này.

| Dữ liệu ban đầu | Số lượng |
| --- | ---: |
| Khoa mô phỏng đã nộp | 2/2: A 24 GOC, B 12 GOC |
| Lớp nguồn | 3: A1, A2, B |
| Kiến nghị gốc | 36, từ Sinh viên và GVCN |
| GOC chưa phân loại | 24, nhãn DEMO KN-01 đến KN-24 |
| GOC đã gán đơn vị | 8, nhãn KN-25 đến KN-32; có gán 1 và 2 đơn vị |
| GOC đã gộp | 4, nhãn KN-33 đến KN-36 |
| Bản tổng hợp có sẵn | 2, mỗi bản giữ 2 nguồn nguyên văn, có nguồn khác Khoa |
| Dòng inbox | 38, hai trang ở size25 |

Danh mục xử lý bổ sung 4 đơn vị synthetic thuộc nguồn SHCN đang cấu hình: `DEV-KN-CTSV`, `DEV-KN-CSVC`, `DEV-KN-DAOTAO` (nhánh100), `DEV-KN-KHOA` (nhánh199); is_us1, hiện diện nguồn, không lưu trữ. Có thể chọn nhiều, lọc theo tên/mã và xuất Excel theo đơn vị. Không sửa các đơn vị có sẵn hoặc schema/Entity Foundation.

Để thử gộp cùng ý, chọn **KN-01/02/03** (Wi-Fi, ba lớp khác nhau) hoặc **KN-04/05/06** (quạt/máy chiếu). Để thử sửa/tách ngay, tìm **“Tổng hợp”** để thấy hai bản gộp sẵn, mở chi tiết đối chiếu nguyên văn rồi dùng **Sửa tổng hợp / Tách gộp**. Gán hàng loạt có thể chọn CTSV + CSVC. Excel có hai sheet `Tong hop kien nghi` và `Chi tiet kien nghi goc`.

**Phạm vi mô phỏng:** đây là dữ liệu cho inbox/phân loại/gộp/tách/Excel. Các mốc báo cáo/biên bản đã nộp là trạng thái synthetic có nhãn/provenance `SYNTHETIC_NO_CA`, không phát sinh chữ ký, chứng thư hoặc artifact giả `cryptographic_verified`. Không có PDF ký CA mới; tab báo cáo DEMO hiển thị “PDF chưa sẵn sàng”. Muốn xem PDF ký thật hiện có, chọn lại đợt68/báo cáo Khoa B/PDF35. Không coi fixture này là kiểm CA end-to-end.

## Công cụ, guard và chạy lại

Từ root `ctsv`, PowerShell7:

```powershell
pwsh -NoProfile -File ./tools/dev/shcn/seed-kien-nghi-demo.ps1 -Action plan
pwsh -NoProfile -File ./tools/dev/shcn/seed-kien-nghi-demo.ps1 -Action seed
pwsh -NoProfile -File ./tools/dev/shcn/seed-kien-nghi-demo.ps1 -Action status
pwsh -NoProfile -File ./tools/dev/shcn/seed-kien-nghi-demo.ps1 -Action smoke
pwsh -NoProfile -File ./tools/dev/shcn/smoke-kien-nghi-demo.ps1
```

Gói **`ctsv.shcn.dev.recommendations-demo` 1.0.0**, extended property ledger **`shcn_dev_recommendations_demo_v1`** lưu round/template/notice/audience/schedule/minutes/report/original/unit IDs và stage. Guard checkout/ports, DEV2022/ctsv_dev, owner, marker, compat160/collation; prefix/ledger chặn takeover, đơn vị mất/inactive thì dừng, không tự khôi phục. Tạo fixture trong Serializable transaction và session applock; audit `SHCN_DEV_KN_DEMO_SEEDED`. Chọn GOC khi report còn nháp rồi mới khóa mô phỏng; trigger V80 giữ nguyên. Phân loại 8 dòng và gộp 2 nhóm qua **API nghiệp vụ thật** bằng Chuyên viên. Stage BASE_READY hỗ trợ đối chiếu kết quả đã ghi trước khi tiếp tục, không blind retry merge sau timeout.

Đã chạy seed lần đầu READY, chạy lại `Created=false`, không thêm dòng hoặc đặt lại nội dung/đơn vị người dùng đã sửa. Không có action reset/delete; seed READY chỉ kiểm ownership/đọc trạng thái. **23 nhóm bảo vệ** không đổi: toàn bộ dữ liệu SHCN ngoài round owned mới, Flyway, các ledger ký/artifact, tài khoản/role/scope cũ và đơn vị ngoài bốn mã owned. Không migrate, đổi password/grant hoặc gọi CA. Mã đặt phòng của lịch donor không được dùng lại; lần tạo thử đầu gặp unique booking ID và đã rollback toàn bộ, sau đó seed bỏ tham chiếu booking khi clone lịch DEMO.

## Kiểm chứng thực tế

HTTP/SQL thật: Chuyên viên đọc **2/2 Khoa, 38 dòng, 4 đơn vị**, tải XLSX; Thư ký và Trưởng khoa gọi inbox nhận **403**. API assign/merge đã tạo đúng dữ liệu mẫu và audit. Seed lặp no-op, 23 nhóm protected unchanged. Logs JSON `target/shcn-kn-dev-seed/{plan,seed-first,seed,status,smoke}.json`; schema-plan ở cùng thư mục. Không có password/token trong evidence.

Chrome/Playwright desktop **1440×1000**, Auth/HTTPS/SQL thật, không mock API: **6 nhóm PASS** về ngữ cảnh/nguồn, phân trang38, lọc Khoa B/chưa phân loại8, chọn nhiều/multi-unit/merge dialog, hai nhóm có đủ nguồn và edit/split dialog, tải Excel toàn đợt/theo CSVC, dữ liệu gốc nguyên vẹn. Modal được mở kiểm và đóng; **0 ghi SHCN trong browser smoke**, không tự tách/sửa dữ liệu chuẩn bị cho owner. Hai download XLSX đã kiểm ZIP/XML/tên hai sheet và dữ liệu tên đơn vị, đã xem ảnh desktop.

Evidence `target/shcn-kn-dev-seed/browser/report.json`, ảnh `01-receipts-demo.png`, `02-multi-unit-ready.png`, `03-summary-provenance.png`, `04-split-ready.png`, `05-unit-filter.png`; file `all-round.xlsx` và `unit-csvc.xlsx`. Không sửa code runtime hoặc chạy lại toàn suite vì lượt này chỉ provisioning/seed và smoke. Không có DB test riêng được cấp, không chạy SQL IT/reset trên DEV.
