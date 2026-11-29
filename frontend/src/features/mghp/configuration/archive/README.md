# Archive đợt MGHP completed

RoundArchive được lazy-load từ ConfigurationWorkspace cho chuyên viên và status completed. Bốn mục cạnh Back; các trạng thái khác giữ workspace hiện hành. Mỗi component chỉ đọc API ARC01–04, không gọi ký/công bố/duyệt.

- ArchiveOverview: counters/classifier, policy snapshot, actual milestones.
- ArchiveApplications: server filters/page, readonly dossier snapshot, submission/PDF, supplement response/history, review/publication.
- Delta28/11: readonly V1 checklist history uses `ChecklistHistoryList`; backend filters by this archive's submission IDs. No latest-global substitution, no write/check action in archive.
- ArchiveHistory: source events + planned history, missing/derived distinct.
- ArchiveDocuments: source document versions, original/step outputs and published results.
- ArchiveShared: feature-local modal/pager; PDF reuses shared/ui/pdf/PdfViewer with authenticated bytes. No private viewer, iframe or cloud URL.
- model: completed predicate, URL state, labels and errors. Policy filter survives refresh; round key prevents cross-round state.

DTO/SQL owned by MGHP RoundArchiveController/Reads/Repository. IDs opaque strings, totals numeric. Do not use latest global dossier/benefit to replace old round source. Missing actual/file remains explicit. No generic archive engine or dependency on other business modules.
