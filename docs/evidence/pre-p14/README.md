# PRE-P14-01 — Evidence28/11/2026

[Báo cáo và lệnh thực chạy](../../pre-p14-archive-evidence.md) · [Manifest kiểm thử](manifest.json) · [Đối chiếu DB](dev-preservation.txt).

Ảnh dưới đây là React/Spring/SQL `ctsv_dev` thật; dữ liệu synthetic có sẵn. Không phải prototype. PASS dựa trên assertions ghi trong báo cáo/manifest, không chỉ chụp ảnh. G8 WAIVED BY OWNER.

| Nhóm | Ảnh |
|---|---|
| Tổng quan | [Bốn mục và số liệu](01-overview.png) |
| Hồ sơ | [Danh sách](02-applications.png), [Kê khai](03-dossier.png), [Bản nộp](04-submissions.png), [PDF](05-application-pdf.png), [Bổ sung/lịch sử](06-dossier-history.png) |
| Lịch sử | [Tất cả](07-history.png), [Trang2](20-history-page-2.png), [Công bố và một mốc hoàn tất](21-publication-history-one-completion.png) |
| Văn bản/kết quả | [Tổng quan](09-documents-results.png), [BB gốc](10-minutes-original.png), [Sau CV](11-minutes-step-1.png), [Sau PHT](11-minutes-step-2.png) |
| Quyết định | [Gốc](19-decision-file-0.png), [Sau PP](19-decision-file-1.png), [Sau PHT](19-decision-file-2.png) |
| Mobile | [Hồ sơ](12-mobile-applications.png), [Tổng quan](13-mobile-overview.png) |
| Trạng thái/quyền | [Closed không có archive](14-closed-no-archive.png), [SV](15-no-archive-student.png), [Admin](15-no-archive-admin.png), [PP](15-no-archive-pp.png), [PHT](15-no-archive-pht.png) |
| Lỗi/legacy | [Lỗi GET có kiểm soát](16-transport-error.png), [Completed thiếu actual](17-legacy-completed.png), [Văn bản legacy](18-legacy-documents.png) |

Không lưu password, JWT, browser storage state hoặc trace xác thực. Không ghi fixture DEV, không gọi ký CA mới; SQL/HTTP fixture chạy trên DB test riêng được cấp.
