# Đồng bộ học phí toàn bộ từ Đào tạo — source cập nhật17/12/2026

Baseline remote17/12: Đào tạo origin/main ac303fe/sourceV10; CTSV origin/main cadde80/sourceV107. Owner chốt tổng hợp hai bảng tại CTSV khi đồng bộ, không thêm bảng tổng nguồn. Các kết quả SQL/DEV16/12 phía dưới thuộc sourceV9/V103 và dataset cũ; lượt cập nhật tài liệu17/12 không kết nối DB, chạy seed/migration/test hoặc xác minh lại các số đó.

**Quy tắc vận hành đã có:** agent kiểm migration trên DB test; **owner tự chạy migrate trên DEV**. `ctsv/dev.ps1 migrate` và `daotao/dev.ps1 setup` đều ghi schema DEV, không phải lệnh build thuần. Lượt16/12 agent đã thực hiện các bước DEV không đúng quy tắc đó: CTSV98→103, Đào tạo8→9, seed và một lượt ALL. Hiện trạng được ghi lại để owner kiểm soát; không coi đây là quyền tiếp tục migrate DEV, không tự rollback/repair history. Sau nhắc lại của owner đã dừng ghi DEV. Lượt17/12 chỉ sửa tài liệu, không kết nối DB hoặc cấp thêm quyền vận hành.

## Contract nguồn và mapping

| Resource / GET (CT-26) | Bảng dòng Đào tạo | Trường tiền | Đích tổng CTSV |
|---|---|---|---|
| tuition-paid-lines / `/api/dao-tao/hoc-phi-nop` | HocPhiNop | HocPhiNop → paid_amount nullable | hoc_phi_sinh_vien_ky.hoc_phi_da_nop |
| tuition-due-lines / `/api/dao-tao/hoc-phi-can-nop` | HocPhiCanNop | SoTien → due_amount nullable | hoc_phi_sinh_vien_ky.hoc_phi |

Mỗi dòng có source_id, student_source_id, student_record_code, plan_source_id, semester_code và một trường tiền. source_id nằm ở envelope item; các trường còn lại ở data. ID/reference/version/decimal dùng chuỗi theo schema, không Number/float. Decimal nguồn và tổng lưu là decimal(28,10), không tự làm tròn. Due âm ở dòng raw vẫn được truyền nguyên để cộng các điều chỉnh đúng.

Đào tạo giữ mã kỳ raw `xx20` và `xx21`, FK tới đúng KeHoach raw. CTSV kiểm FK/code rồi chuẩn hóa `xx21→xx20` cùng năm; `xx10` không đổi. Hai tập được SUM riêng theo student_source_id+kỳ chuẩn rồi ghép union. Không JOIN các dòng nhiều-nhiều, SUM DISTINCT, chọn latest, hoặc lọc Dot/HienThi. Các ID local, source PK và MaHS có miền riêng.

NULL ở từng dòng của cả paid_amount và due_amount đều được tính bằng 0; thiếu toàn bộ một phía cũng dùng 0. Tổng âm/dương/0 của cả hai khoản đều được đồng bộ và lưu nguyên giá trị. Không bỏ nhóm, ABS/clamp hoặc đổi số âm thành 0. Báo cáo chỉ ghi nhận các nhóm có tổng due âm đã lưu. Chính sách này thuộc tầng SYNC/Foundation; điều kiện Không xét do học phí NULL hoặc <=0 của HB là task HPKX đang PLANNED, chưa được triển khai bởi sửa đổi này. Tiền học bổng/Hội đồng vẫn theo miền nghiệp vụ riêng hiện hành.

## Đơn vị đồng bộ và transaction

Hai resource là `kind=TUITION_INPUT`, cùng target tổng, không phải hai mapper trực tiếp. Registry giữ kiểm unique target cho25 resource trực tiếp, đã gồm Lớp học phần; JdbcFoundationTarget từ chối input học phí. ALL hiện gồm27 loại dữ liệu:25 trực tiếp cộng hai đầu vào học phí. CUSTOM phải chọn đủ cặp; standalone chọn một tên trong cặp sẽ chạy cả cặp, không công bố riêng một cột. Retry bao gồm cả cặp khi một phía cần phục hồi. DAG phụ thuộc plans/students và các ancestor của chúng; quyền quản trị SYNC, service key và allowlist hiện hành giữ nguyên.

Mỗi lượt luôn yêu cầu full export cả hai nguồn, kể cả khi đã có checkpoint. HTTP ở ngoài SQL transaction. CTSV dùng map tổng hợp có giới hạn bởi 250.000 dòng/128MiB/120 giây mỗi export, trang tối đa 500; không lưu mirror chi tiết lâu dài. Metadata mỗi trang, thứ tự source_id, cursor, mode, giới hạn, schema phải đúng. Tổng được tính lại từ đầu mỗi lượt, không cộng vào số đã lưu.

Chỉ ghép export cùng source_epoch và to_version. Khác upper/epoch hoặc export hết hạn thì bỏ cả cặp và thử lại, tối đa 3 cặp; hết lượt giữ nguyên bộ tiền cũ. Đây là kiểm bảo thủ trên CT version toàn DB; cần kiểm vận hành khi nguồn có nhiều ghi đồng thời. Chưa triển khai endpoint snapshot chung cho hai tập và chưa nới kiểm này.

Cả hai resource lock/generation/owner trên cùng một dedicated SQL session, tham gia group/read gate/fence hiện có. Một transaction cuối kiểm cha và ownership, resolve identity, upsert đúng tổng, reconcile absent, ghi hai checkpoint, hai run SUCCESS, báo cáo và audit. Group items cũng thành SUCCESS trong transaction đó. Completion giải phóng export sau kết quả commit; lỗi cleanup không ghi lại tiền. Unknown commit ACK đọc lại cả hai run để xác định đã commit, không áp thêm số tiền.

Aggregate identity là `tuition:<student_source_id>:<kỳ chuẩn>` trong miền hệ nguồn; không giả source_id của dòng raw. Mapping `tuition-full-sum-21-to-20-1`. Target PK local ổn định; hash chỉ căn cứ identity/code/tổng/mapping, không export ID. Replay không đổi tiền/presence là no-op, giữ timestamp, hash và lineage lần ghi trước. Target giữ FK hai run lần thay đổi thực. Run/audit luôn có hai export/checkpoint nguồn của lần kiểm mới.

Không tự nhận hàng manual/legacy/khác hệ nguồn cùng SV+kỳ, hoặc tự gộp hàng raw kỳ21 đã có trong CTSV; chặn `BASELINE_CONFIRMATION_REQUIRED` để đối chiếu và quyết định riêng. Không dùng xác nhận baseline của units để cấp quyền nhận học phí legacy. Xóa dòng nguồn/chuyển kỳ/chuyển SV được phản ánh bằng full refresh, chuyển hàng tổng cũ thành absent, không DELETE vật lý.

## Báo cáo và tương thích Học bổng

Lịch sử quản trị SYNC `/luot` thêm field nullable `reconciliation`. Run cũ và resource khác trả null. Báo cáo có mappingVersion, paidRunId, dueRunId, paidRows, dueRows, totalGroups, publishedGroups, paidOnlyGroups, dueOnlyGroups, negativeDueGroupCount, missingSidePolicy=ZERO, nullAmountPolicy=ZERO, negativeDuePolicy=KEEP_SIGNED. negativeDueGroups chứa source student ID/kỳ chuẩn/tổng due âm đã lưu, tối đa 100 chi tiết, cờ negativeDueDetailsTruncated. publishedGroups bằng totalGroups: không có nhóm bị bỏ qua vì số tiền âm. Không đưa MaHS/họ tên vào báo cáo.

Lượt xét mới dùng `KKHT-GROUPS-FULL-3`, result format4, used-values3, run-source pages3, output digest3. Công thức vẫn due×A/B/C và HALF_UP cuối; quỹ vẫn 8% paid toàn nhóm, kể cả paid âm. Fund basis mới format2. FULL-1/result2 và FULL-2/result3 giữ cách đọc, hash và guard cũ; FULL-2 vẫn dùng page2 và due. Không UPDATE snapshot/result/export/receipt/Council/review lịch sử. JSON public result.tuition vẫn là paid; amountBasis.tuition là due cho phiên mới. UI chấp nhận fund basis1/2, basis1 vẫn không nhận tổng paid âm.

## Schema và trình tự rollout

Đào tạo V9 tạo đúng HocPhiNop/HocPhiCanNop và bật CT. Nop giữ ID CSV duy nhất; CanNop dùng identity nội bộ, IDGoc và UQ raw(MaHS,IDCode,Dot,IDGoc), không gộp kỳ trong khóa import. DuLieuGoc giữ provenance JSON; CanNop có TepNguon. Không có bảng projection tổng nguồn.

CTSV V100 thêm lineage/báo cáo và cho phép signed due/paid ở mapping mới. SQL IT phát hiện cần GO giữa ADD cột và CHECK; đã sửa trước lần áp V100 thành công đầu tiên. V101 mở result4/fund basis2 cùng guard/trigger phiên mới. Sau khi áp, checksum V100/V101 được giữ nguyên, không repair/backfill.

V102 mở giới hạn tổng mục của nhóm từ25 lên26. V103 mở giới hạn thứ tự mục từ25 lên26. Việc tách thành hai bản vá phát sinh vì agent đã áp V102 lên DEV quá sớm trước khi kiểm hết CHECK liên quan; không sửa V102 đã áp để che lịch sử. Đó là cận của V102/V103 ở mốc16/12. V107 nay mở cả hai CHECK lên1..27 cùng WITH CHECK để thêm Lớp học phần; không sửa checksum các migration cũ. Writer bảng tạm học phí dùng COLLATE DATABASE_DEFAULT để tương thích tempdb Latin và DB Vietnamese.

Nguồn Khoa CTĐT đã có tại V10/V107: Nganh.KhoaQLID → management_unit_source_id → chuong_trinh_dao_tao.khoa_quan_ly_id (FK don_vi.id). V10/V107 còn thêm LopHocPhan/lop_hoc_phan. Việc đổi mọi bộ lọc HB sang Khóa/Khoa/CTĐT hoặc nhóm CTĐT thuộc NCTDT-08 tại CTSV, đang PLANNED; không coi cột nguồn là consumer HB đã đổi.

**Seed hiện hành:** runner Đào tạo yêu cầu V10/SNAPSHOT/27 bảng CT, mặc định .local/seed_sis_dev_27_tables.sql; -SqlFile cho phép file khác. File tổng ngoài Git và chưa có trong checkout đã đọc17/12; ghi chú452.247 dòng chưa được xác minh. ForceReplace chỉ đặt session context sis_seed_allow_replace=1, nội dung SQL quyết định việc thay dữ liệu; runner mới không còn guard riêng cấm ForceReplace khi đã có học phí. Phân biệt full seed với append, không hướng dẫn chạy hai cách nối tiếp hoặc dùng cờ để né lỗi. [Runbook Đào tạo hiện hành](../../../daotao/tools/dev/README.md).

**Dataset/patch lịch sử16/12:** .local/seed_sis_dev_tuition.sql + manifest bổ sung đúng roster seed nền7.354 SV, giữ raw/kỳ/import keys; kiểm V9 thành công trong history (không yêu cầu maxversion=9), FK/identity/conflict và append trong transaction. Đã lưu22.439 paid +19.123 due, seed nền giữ nguyên; không cần Python. Đây không là mặc định seed mới, chưa chứng minh chạy lặp hoặc tương thích mọi bộ seed tổng V10. Append tùy chọn phải đối chiếu file/roster/schema, không ForceReplace.

Thứ tự vận hành: agent kiểm phần bị tác động trên DB test có guard và bàn giao → owner kiểm/bảo toàn DEV, tự migrate tới source yêu cầu → chọn đúng seed tổng hoặc patch append theo file/dataset cụ thể nếu cần → provider mở đủ27 loại → SYNC full pair → đối chiếu tiền/lịch sử. Không reset checkpoint, repair checksum hoặc tự nhận dữ liệu legacy để ép thành công; ForceReplace chỉ dành trường hợp owner chủ đích thay dữ liệu đã kiểm SQL, không phải bước append/migrate mặc định. Build dọn riêng bản sao SQL trong target/classes/db/migration không còn ở source; không xóa migration nguồn hoặc log test. Setup SIS dùng migrate với validateOnMigrate=true để cho phép migration pending đồng thời vẫn kiểm checksum đã áp; standalone validate sau migrate.

Mốc16/12 đã nhận V99 và bàn giao bản vá qua hai nhánh feature. Các thay đổi này nay đã vào main; baseline source hiện tại là cadde80/ac303fe như đầu tài liệu. Lượt17/12 chỉ hiệu chỉnh tài liệu, không tự commit/push.

## Kết quả lịch sử HP-SYNC-06/07 ngày16/12 và giới hạn hiện hành

- CTSV320 unit/MockMvc/HTTP loopback; Đào tạo137 unit/catalog; frontend22 Node và build TS/Vite;19 guard tool checks. Đây là các tầng riêng, không cộng lặp/rerun thành ca mới.
- SQL nguồn35 ca fresh/upgrade/DDL/CT/schema. SQL CTSV13 ca schema/upgrade/Hibernate;55 ca hai backend HTTP+SQL bao gồm ALL26, full-pair, kỳ21→20, signed/NULL, replay/rollback/absence;36 ca HB worker/publisher/selection/upgrade và integrity gồm paid âm. 13 ca schema chạy sau sửa V100; fresh đến V103 được kiểm trong bộ55, upgrade/current schema V103 còn được kiểm trong bộ36.
- DB HB mặc định ctsv_hocbong_test ởV89 bị guard V90 yêu cầu owner cleanup; không dọn/xóa dữ liệu hoặc sửa guard. Bộ36 dùng opt-in DB hiện hành ctsv_hocbong_nctdt07_fresh_test có đúng owner/marker qua helper đã có; không dùng DEV thay DB test. Các lượt FAIL trước sửa vẫn giữ log trong target và bàn giao.
- DEV ALL group041240ab-79dd-49df-a937-18dccadc9f64 SUCCESS, readiness26/26, dirty/missing/error/running=0. Receipt replay cùng Idempotency-Key trả đúng group cũ.
- Đối chiếu đọc tất cả11.121 nhóm SV/kỳ: thiếu parent/target và lệch tiền đều0; paid-only1.234, due-only186, due âm3 nhóm đều lưu. Hai checkpoint cùng epoch/ct_version2; raw20/21 còn riêng tại SIS.25 bảng HB giữ nguyên SHA256 toàn bộ dữ liệu có thứ tự PK qua nâng DEV và SYNC.
- Hai DB DEV có COPY_ONLY backup + VERIFYONLY trước nâng; metadata backup và fingerprint ở target riêng, không Git. Không tự restore. Kiểm lại dữ liệu bằng `tools/dev/hocbong/Check-TuitionSync.ps1` chỉ đọc, in số đếm chứ không mã SV/tên/số tiền cá nhân.
- Không triển khai HPKX; FULL-3 hiện vẫn là baseline signed-paid, không được hiểu là điều kiện Không xét theo học phí đã có. Chuỗi xét toàn roster thật/Excel cuối/Hội đồng/ký/công bố và owner UX không được tuyên bố đã nghiệm thu. UI browser cho report học phí chưa chạy trong lượt này; API/SQL thật và Node/build không thay kết quả đó.

Phần còn thiếu: browser báo cáo học phí, chạy lặp seed phù hợp khi có SQL thực và kiểm tác động V10/V107 trên đúng baseline. Các test mới của remote chưa được chạy lại trong lượt tài liệu; DB/runtime/seed tổng mới NOT VERIFIED. DATN chỉ đang map phan_loai_tot_nghiep_nguon, chưa cấp du_dieu_kien_tot_nghiep.
