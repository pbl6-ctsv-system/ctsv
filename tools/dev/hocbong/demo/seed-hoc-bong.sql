-- CTSV DEV / Học bổng. Chạy cả batch trong SSMS, mặc định chỉ xem trước.
-- Bản ghi thật đã liên kết không bao giờ bị đổi chủ. Không tắt trigger/FK.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_WARNINGS ON;
SET ANSI_PADDING ON;
SET QUOTED_IDENTIFIER ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME() <> N'ctsv_dev' OR @@TRANCOUNT<>0 OR ISNULL(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),N'')<>N'DEV2022'
 THROW 52001,N'Chỉ chạy riêng trên DEV2022 / ctsv_dev.',1;

DECLARE @apply bit=0, @approved varchar(64)='', @issuer nvarchar(512)=N'https://127.0.0.1:8443';
DECLARE @passwords table(n int primary key, encoded varchar(512) not null);
-- ARGON2_ROWS
DECLARE @actor bigint=(SELECT nguoi_tao_id FROM dbo.hb_nhom_ctdt WHERE id=1 AND ten=N'T_DT' AND da_xoa=0),
 @role bigint=(SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER' AND TrangThai=1),
 @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),@lock int;
IF @actor IS NULL OR @role IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.he_thong_ngoai WHERE id=1 AND ma=N'DEV-SIS-SYNC')
 OR NOT EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id=@actor AND ma_nha_cung_cap=@issuer)
 OR NOT EXISTS(SELECT 1 FROM dbo.kkht_phien_ban_quy_tac WHERE id=1 AND so_quyet_dinh=N'1414/QĐ-ĐHBK' AND phien_ban=1 AND trang_thai='used')
 THROW 52002,N'Kiểm tra tài khoản tạo nhóm T_DT, issuer và vai trò CTSV_USER.',1;
DECLARE @map table(yr int,faculty bigint,grp nvarchar(64),code nvarchar(128) primary key);
-- Mã chương trình theo danh mục DEV, không phụ thuộc ID CTĐT.
INSERT @map VALUES
(2020,2,N'C1',N'1013014'),
(2020,2,N'C1',N'1013016'),
(2021,2,N'C1',N'1013015'),
(2021,2,N'C1',N'1013019'),
(2022,2,N'C1',N'1013017'),
(2022,2,N'C1',N'1013020'),
(2023,2,N'C1',N'1013018'),
(2023,2,N'C1',N'1013021'),
(2024,2,N'C1',N'1013022'),
(2024,2,N'C1',N'1013023'),
(2025,2,N'C1',N'1013024'),
(2026,2,N'C1',N'1013026'),
(2026,2,N'CKHK_TA',N'1017014'),
(2020,2,N'CKHK',N'1017001'),
(2020,2,N'CKHK',N'1017003'),
(2021,2,N'CKHK',N'1017002'),
(2021,2,N'CKHK',N'1017004'),
(2022,2,N'CKHK',N'1017005'),
(2022,2,N'CKHK',N'1017007'),
(2023,2,N'CKHK',N'1017006'),
(2023,2,N'CKHK',N'1017008'),
(2024,2,N'CKHK',N'1017009'),
(2024,2,N'CKHK',N'1017010'),
(2025,2,N'CKHK',N'1017011'),
(2026,2,N'CKHK',N'1017013'),
(2026,2,N'CDT_TN',N'1014030'),
(2020,2,N'CDT',N'1014013'),
(2020,2,N'CDT',N'1014017'),
(2021,2,N'CDT',N'1014015'),
(2021,2,N'CDT',N'1014021'),
(2022,2,N'CDT',N'1014018'),
(2022,2,N'CDT',N'1014023'),
(2023,2,N'CDT',N'1014020'),
(2023,2,N'CDT',N'1014024'),
(2024,2,N'CDT',N'1014025'),
(2024,2,N'CDT',N'1014026'),
(2025,2,N'CDT',N'1014027'),
(2026,2,N'CDT',N'1014029'),
(2020,2,N'CDTCLC',N'1014014'),
(2020,2,N'CDTCLC',N'1014019'),
(2021,2,N'CDTCLC',N'1014016'),
(2021,2,N'CDTCLC',N'1014022'),
(2020,2,N'HTCN',N'1035002'),
(2020,2,N'HTCN',N'1035004'),
(2021,2,N'HTCN',N'1035003'),
(2021,2,N'HTCN',N'1035007'),
(2022,2,N'HTCN',N'1035005'),
(2022,2,N'HTCN',N'1035008'),
(2023,2,N'HTCN',N'1035006'),
(2023,2,N'HTCN',N'1035009'),
(2024,2,N'HTCN',N'1035010'),
(2024,2,N'HTCN',N'1035011'),
(2025,2,N'HTCN',N'1035012'),
(2026,2,N'HTCN',N'1035014'),
(2020,2,N'PFIEV1',N'1233003_101'),
(2020,2,N'PFIEV1',N'1236002'),
(2021,2,N'PFIEV1',N'1233007_101'),
(2021,2,N'PFIEV1',N'1236003'),
(2022,2,N'PFIEV1',N'1233014_101'),
(2022,2,N'PFIEV1',N'1236004'),
(2023,2,N'PFIEV1',N'1233015_101'),
(2023,2,N'PFIEV1',N'1236005'),
(2024,2,N'PFIEV1',N'1233019_101'),
(2024,2,N'PFIEV1',N'1236006'),
(2025,2,N'PFIEV1',N'1233020_101'),
(2026,2,N'PFIEV1',N'1233021_101'),
(2026,3,N'ATTT',N'1024045'),
(2020,3,N'T_PFIEV',N'1235002'),
(2020,3,N'T_PFIEV',N'1233013'),
(2021,3,N'T_PFIEV',N'1235003'),
(2021,3,N'T_PFIEV',N'1233018'),
(2022,3,N'T_PFIEV',N'1235004'),
(2023,3,N'T_PFIEV',N'1235005'),
(2023,3,N'T_PFIEV',N'1233015_102'),
(2024,3,N'T_PFIEV',N'1235006'),
(2024,3,N'T_PFIEV',N'1233019_102'),
(2025,3,N'T_PFIEV',N'1233020_102'),
(2026,3,N'T_PFIEV',N'1233021_102'),
(2022,3,N'T_Nhat',N'1021081'),
(2022,3,N'T_Nhat',N'1024003'),
(2023,3,N'T_Nhat',N'1021085'),
(2023,3,N'T_Nhat',N'1024006'),
(2024,3,N'T_Nhat',N'1024009'),
(2024,3,N'T_Nhat',N'1024022'),
(2025,3,N'T_Nhat',N'1024033'),
(2026,3,N'T_Nhat',N'1024043'),
(2026,3,N'T',N'1024042'),
(2020,3,N'T_DT',N'1021053'),
(2020,3,N'T_DT',N'1021089'),
(2020,3,N'T_DT',N'1021086'),
(2020,3,N'T_DT',N'1021087'),
(2021,3,N'T_DT',N'1021067'),
(2021,3,N'T_DT',N'1024010'),
(2022,3,N'T_DT',N'1021079'),
(2022,3,N'T_DT',N'1024001'),
(2022,3,N'T_DT',N'1024028'),
(2022,3,N'T_DT',N'1024027'),
(2022,3,N'T_DT',N'1024029'),
(2022,3,N'T_DT',N'1024030'),
(2022,3,N'T_DT',N'1024024'),
(2022,3,N'T_DT',N'1024023'),
(2022,3,N'T_DT',N'1024025'),
(2022,3,N'T_DT',N'1024026'),
(2023,3,N'T_DT',N'1021083'),
(2023,3,N'T_DT',N'1024039'),
(2023,3,N'T_DT',N'1024038'),
(2023,3,N'T_DT',N'1024040'),
(2023,3,N'T_DT',N'1024041'),
(2023,3,N'T_DT',N'1024035'),
(2023,3,N'T_DT',N'1024034'),
(2023,3,N'T_DT',N'1024036'),
(2023,3,N'T_DT',N'1024037'),
(2024,3,N'T_DT',N'1024007'),
(2024,3,N'T_DT',N'1024020'),
(2025,3,N'T_DT',N'1024031'),
(2020,3,N'T_CLC_DT',N'1021054'),
(2020,3,N'T_CLC_DT',N'1021092'),
(2020,3,N'T_CLC_DT',N'1021090'),
(2020,3,N'T_CLC_DT',N'1021091'),
(2020,3,N'T_CLC_DT',N'1021095'),
(2020,3,N'T_CLC_DT',N'1021093'),
(2020,3,N'T_CLC_DT',N'1021094'),
(2021,3,N'T_CLC_DT',N'1021068'),
(2021,3,N'T_CLC_DT',N'1024015'),
(2021,3,N'T_CLC_DT',N'1024014'),
(2021,3,N'T_CLC_DT',N'1024016'),
(2021,3,N'T_CLC_DT',N'1024017'),
(2021,3,N'T_CLC_DT',N'1024019'),
(2020,3,N'T_CLC_Nhat',N'1021056'),
(2021,3,N'T_CLC_Nhat',N'1021070'),
(2020,4,N'C4',N'1033015'),
(2020,4,N'C4',N'1033018'),
(2021,4,N'C4',N'1033016'),
(2021,4,N'C4',N'1033022'),
(2022,4,N'C4',N'1033019'),
(2022,4,N'C4',N'1033024'),
(2023,4,N'C4',N'1033021'),
(2023,4,N'C4',N'1033025'),
(2024,4,N'C4',N'1033026'),
(2024,4,N'C4',N'1033027'),
(2025,4,N'C4',N'1033028'),
(2026,4,N'C4',N'1033030'),
(2020,4,N'C4CLC',N'1033014'),
(2020,4,N'C4CLC',N'1033020'),
(2021,4,N'C4CLC',N'1033017'),
(2021,4,N'C4CLC',N'1033023'),
(2026,4,N'PTDS',N'1033031'),
(2026,4,N'KTOTO_TN',N'1036012'),
(2020,4,N'Nhiet',N'1043021'),
(2020,4,N'Nhiet',N'1043024'),
(2021,4,N'Nhiet',N'1043022'),
(2021,4,N'Nhiet',N'1043028'),
(2022,4,N'Nhiet',N'1043025'),
(2022,4,N'Nhiet',N'1043030'),
(2023,4,N'Nhiet',N'1043027'),
(2023,4,N'Nhiet',N'1043031'),
(2024,4,N'Nhiet',N'1043032'),
(2024,4,N'Nhiet',N'1043033'),
(2025,4,N'Nhiet',N'1043034'),
(2026,4,N'Nhiet',N'1043037'),
(2020,4,N'NhietCLC',N'1043020'),
(2020,4,N'NhietCLC',N'1043026'),
(2021,4,N'NhietCLC',N'1043023'),
(2021,4,N'NhietCLC',N'1043029'),
(2021,4,N'KTOTO',N'1036001'),
(2021,4,N'KTOTO',N'1036002'),
(2022,4,N'KTOTO',N'1036003'),
(2022,4,N'KTOTO',N'1036005'),
(2023,4,N'KTOTO',N'1036004'),
(2023,4,N'KTOTO',N'1036006'),
(2024,4,N'KTOTO',N'1036007'),
(2024,4,N'KTOTO',N'1036008'),
(2025,4,N'KTOTO',N'1036009'),
(2026,4,N'KTOTO',N'1036011'),
(2020,4,N'KTTT',N'1032009'),
(2020,4,N'KTTT',N'1032011'),
(2021,4,N'KTTT',N'1032010'),
(2021,4,N'KTTT',N'1032014'),
(2022,4,N'KTTT',N'1032012'),
(2022,4,N'KTTT',N'1032015'),
(2023,4,N'KTTT',N'1032013'),
(2023,4,N'KTTT',N'1032016'),
(2024,4,N'KTTT',N'1032018'),
(2025,4,N'KTTT',N'1032019'),
(2026,4,N'KTTT',N'1032021'),
(2025,4,N'QLNL',N'1043035'),
(2026,4,N'QLNL',N'1046002'),
(2020,5,N'ES',N'1232013'),
(2020,5,N'ES',N'1232016'),
(2021,5,N'ES',N'1237001'),
(2021,5,N'ES',N'1237002'),
(2021,5,N'ES',N'1232014'),
(2022,5,N'ES',N'1237003'),
(2022,5,N'ES',N'1237004'),
(2022,5,N'ES',N'1232015'),
(2023,5,N'ES',N'1232002'),
(2023,5,N'ES',N'1237005'),
(2023,5,N'ES',N'1237006'),
(2024,5,N'ES',N'1237007'),
(2024,5,N'ES',N'1232020'),
(2025,5,N'ES',N'1237008'),
(2025,5,N'ES',N'1232004'),
(2026,5,N'ES',N'1239001'),
(2026,5,N'TDH_TN',N'1052032'),
(2026,5,N'D_TN',N'1051053'),
(2020,5,N'D',N'1051015'),
(2020,5,N'D',N'1051020'),
(2020,5,N'D',N'1051034'),
(2021,5,N'D',N'1051016'),
(2021,5,N'D',N'1051028'),
(2021,5,N'D',N'1051039'),
(2021,5,N'D',N'1051038'),
(2022,5,N'D',N'1051025'),
(2022,5,N'D',N'1051030'),
(2022,5,N'D',N'1051044'),
(2022,5,N'D',N'1051043'),
(2023,5,N'D',N'1051027'),
(2023,5,N'D',N'1051031'),
(2023,5,N'D',N'1051045'),
(2024,5,N'D',N'1051032'),
(2024,5,N'D',N'1051037'),
(2025,5,N'D',N'1051042'),
(2026,5,N'D',N'1051052'),
(2020,5,N'DCLC',N'1051014'),
(2020,5,N'DCLC',N'1051026'),
(2020,5,N'DCLC',N'1051036'),
(2020,5,N'DCLC',N'1051035'),
(2021,5,N'DCLC',N'1051017'),
(2021,5,N'DCLC',N'1051029'),
(2021,5,N'DCLC',N'1051041'),
(2021,5,N'DCLC',N'1051040'),
(2020,5,N'TDH',N'1052016'),
(2020,5,N'TDH',N'1052019'),
(2021,5,N'TDH',N'1052017'),
(2021,5,N'TDH',N'1052023'),
(2022,5,N'TDH',N'1052020'),
(2022,5,N'TDH',N'1052025'),
(2023,5,N'TDH',N'1052022'),
(2023,5,N'TDH',N'1052026'),
(2024,5,N'TDH',N'1052027'),
(2024,5,N'TDH',N'1052028'),
(2025,5,N'TDH',N'1052029'),
(2026,5,N'TDH',N'1052031'),
(2020,5,N'TDHCLC',N'1052015'),
(2020,5,N'TDHCLC',N'1052021'),
(2021,5,N'TDHCLC',N'1052018'),
(2021,5,N'TDHCLC',N'1052024'),
(2020,5,N'PFIEV2',N'1233003_105'),
(2020,5,N'PFIEV2',N'1234002'),
(2021,5,N'PFIEV2',N'1233007_105'),
(2021,5,N'PFIEV2',N'1234003'),
(2022,5,N'PFIEV2',N'1233014_105'),
(2022,5,N'PFIEV2',N'1234004'),
(2023,5,N'PFIEV2',N'1233015_105'),
(2023,5,N'PFIEV2',N'1234005'),
(2024,5,N'PFIEV2',N'1233019_105'),
(2024,5,N'PFIEV2',N'1234006'),
(2025,5,N'PFIEV2',N'1233020_105'),
(2026,5,N'PFIEV2',N'1233021_105'),
(2020,6,N'TCLC_KHDL',N'1021055'),
(2020,6,N'TCLC_KHDL',N'1021078'),
(2021,6,N'TCLC_KHDL',N'1021069'),
(2021,6,N'TCLC_KHDL',N'1021098'),
(2022,6,N'T_KHDL',N'1021080'),
(2022,6,N'T_KHDL',N'1024002'),
(2020,6,N'ECE',N'1231020'),
(2020,6,N'ECE',N'1231025'),
(2020,6,N'ECE',N'1231028'),
(2020,6,N'ECE',N'1231027'),
(2021,6,N'ECE',N'1231021'),
(2021,6,N'ECE',N'1231010'),
(2021,6,N'ECE',N'1231009'),
(2022,6,N'ECE',N'1231022'),
(2022,6,N'ECE',N'1231039'),
(2022,6,N'ECE',N'1231040'),
(2023,6,N'ECE',N'1231008'),
(2023,6,N'ECE',N'1238002'),
(2024,6,N'ECE',N'1231036'),
(2024,6,N'ECE',N'1238006'),
(2024,6,N'ECE',N'1238011'),
(2025,6,N'ECE',N'1231046'),
(2025,6,N'ECE',N'1238012'),
(2026,6,N'ECE',N'1231049'),
(2026,6,N'ECE',N'1238013'),
(2026,6,N'T_TN',N'1024046'),
(2026,6,N'DT_TN',N'1064055'),
(2020,6,N'DT',N'1064020'),
(2020,6,N'DT',N'1064036'),
(2021,6,N'DT',N'1064021'),
(2021,6,N'DT',N'1064030'),
(2021,6,N'DT',N'1064041'),
(2021,6,N'DT',N'1064042'),
(2022,6,N'DT',N'1064027'),
(2022,6,N'DT',N'1064032'),
(2022,6,N'DT',N'1064051'),
(2022,6,N'DT',N'1064049'),
(2022,6,N'DT',N'1064050'),
(2023,6,N'DT',N'1064029'),
(2023,6,N'DT',N'1064033'),
(2024,6,N'DT',N'1064034'),
(2024,6,N'DT',N'1064040'),
(2025,6,N'DT',N'1064047'),
(2026,6,N'DT',N'1064053'),
(2020,6,N'DTCLC',N'1064019'),
(2020,6,N'DTCLC',N'1064039'),
(2020,6,N'DTCLC',N'1064037'),
(2020,6,N'DTCLC',N'1064038'),
(2021,6,N'DTCLC',N'1064022'),
(2021,6,N'DTCLC',N'1064046'),
(2021,6,N'DTCLC',N'1064044'),
(2021,6,N'DTCLC',N'1064045'),
(2020,6,N'KTMT',N'1065001'),
(2020,6,N'KTMT',N'1065003'),
(2021,6,N'KTMT',N'1065002'),
(2021,6,N'KTMT',N'1065006'),
(2022,6,N'KTMT',N'1065004'),
(2022,6,N'KTMT',N'1065007'),
(2023,6,N'KTMT',N'1065005'),
(2023,6,N'KTMT',N'1065008'),
(2024,6,N'KTMT',N'1065009'),
(2024,6,N'KTMT',N'1065010'),
(2025,6,N'KTMT',N'1065011'),
(2026,6,N'KTMT',N'1065013'),
(2023,6,N'KHDL',N'1021084'),
(2023,6,N'KHDL',N'1024005'),
(2024,6,N'KHDL',N'1024008'),
(2024,6,N'KHDL',N'1024021'),
(2025,6,N'KHDL',N'1024032'),
(2026,6,N'KHDL',N'1024044'),
(2024,6,N'VDT',N'1064035'),
(2025,6,N'VDT',N'1064048'),
(2026,6,N'VDT',N'1064054'),
(2020,7,N'H5',N'1078005'),
(2020,7,N'H5',N'1078007'),
(2021,7,N'H5',N'1078006'),
(2021,7,N'H5',N'1078010'),
(2022,7,N'H5',N'1078008'),
(2022,7,N'H5',N'1078011'),
(2023,7,N'H5',N'1078009'),
(2023,7,N'H5',N'1078012'),
(2024,7,N'H5',N'1078013'),
(2024,7,N'H5',N'1078014'),
(2025,7,N'H5',N'1078015'),
(2026,7,N'H5',N'1078016'),
(2020,7,N'SH',N'1072013'),
(2020,7,N'SH',N'1072015'),
(2021,7,N'SH',N'1072014'),
(2021,7,N'SH',N'1072020'),
(2022,7,N'SH',N'1072017'),
(2022,7,N'SH',N'1072021'),
(2023,7,N'SH',N'1072018'),
(2023,7,N'SH',N'1072022'),
(2024,7,N'SH',N'1072023'),
(2024,7,N'SH',N'1072024'),
(2025,7,N'SH',N'1072029'),
(2026,7,N'SH',N'1072031'),
(2022,7,N'SHYD',N'1072016'),
(2022,7,N'SHYD',N'1072025'),
(2023,7,N'SHYD',N'1072019'),
(2023,7,N'SHYD',N'1072026'),
(2024,7,N'SHYD',N'1072027'),
(2024,7,N'SHYD',N'1072028'),
(2025,7,N'SHYD',N'1072030'),
(2026,7,N'SHYD',N'1072032'),
(2020,7,N'H2',N'1071015'),
(2020,7,N'H2',N'1071018'),
(2021,7,N'H2',N'1071016'),
(2021,7,N'H2',N'1071022'),
(2022,7,N'H2',N'1071019'),
(2022,7,N'H2',N'1071024'),
(2023,7,N'H2',N'1071021'),
(2023,7,N'H2',N'1071025'),
(2024,7,N'H2',N'1071026'),
(2024,7,N'H2',N'1071027'),
(2025,7,N'H2',N'1071028'),
(2026,7,N'H2',N'1071029'),
(2020,7,N'H2CLC',N'1071014'),
(2020,7,N'H2CLC',N'1071020'),
(2021,7,N'H2CLC',N'1071017'),
(2021,7,N'H2CLC',N'1071023'),
(2020,7,N'KTHH',N'1076014'),
(2020,7,N'KTHH',N'1076020'),
(2020,7,N'KTHH',N'1076011'),
(2020,7,N'KTHH',N'1076019'),
(2021,7,N'KTHH',N'1076018'),
(2021,7,N'KTHH',N'1076026'),
(2021,7,N'KTHH',N'1076017'),
(2021,7,N'KTHH',N'1076025'),
(2022,7,N'KTHH',N'1076022'),
(2022,7,N'KTHH',N'1076028'),
(2022,7,N'KTHH',N'1076021'),
(2022,7,N'KTHH',N'1076027'),
(2023,7,N'KTHH',N'1076023'),
(2023,7,N'KTHH',N'1076024'),
(2023,7,N'KTHH',N'1076030'),
(2023,7,N'KTHH',N'1076029'),
(2024,7,N'KTHH',N'1076032'),
(2024,7,N'KTHH',N'1076035'),
(2024,7,N'KTHH',N'1076034'),
(2024,7,N'KTHH',N'1076031'),
(2024,7,N'KTHH',N'1076033'),
(2025,7,N'KTHH',N'1076036'),
(2026,7,N'KTHH',N'1076039'),
(2020,7,N'MT',N'1173012'),
(2020,7,N'MT',N'1173014'),
(2021,7,N'MT',N'1173013'),
(2021,7,N'MT',N'1173017'),
(2022,7,N'MT',N'1173015'),
(2022,7,N'MT',N'1173018'),
(2023,7,N'MT',N'1173016'),
(2023,7,N'MT',N'1173019'),
(2024,7,N'MT',N'1173020'),
(2024,7,N'MT',N'1173021'),
(2025,7,N'MT',N'1173022'),
(2026,7,N'MT',N'1173023'),
(2020,7,N'QLMT',N'1174009'),
(2020,7,N'QLMT',N'1174011'),
(2021,7,N'QLMT',N'1174010'),
(2021,7,N'QLMT',N'1174014'),
(2022,7,N'QLMT',N'1174012'),
(2022,7,N'QLMT',N'1174015'),
(2023,7,N'QLMT',N'1174013'),
(2023,7,N'QLMT',N'1174016'),
(2024,7,N'QLMT',N'1174017'),
(2024,7,N'QLMT',N'1174018'),
(2025,7,N'QLMT',N'1174019'),
(2026,7,N'QLMT',N'1174020'),
(2020,8,N'VLXD',N'1094009'),
(2020,8,N'VLXD',N'1094011'),
(2021,8,N'VLXD',N'1094010'),
(2021,8,N'VLXD',N'1094014'),
(2022,8,N'VLXD',N'1094012'),
(2022,8,N'VLXD',N'1094015'),
(2023,8,N'VLXD',N'1094013'),
(2023,8,N'VLXD',N'1094016'),
(2024,8,N'VLXD',N'1094017'),
(2024,8,N'VLXD',N'1094018'),
(2025,8,N'VLXD',N'1094019'),
(2026,8,N'VLXD',N'1094021'),
(2020,8,N'X1CLC',N'1106004'),
(2020,8,N'X1CLC',N'1106010'),
(2021,8,N'X1CLC',N'1106007'),
(2021,8,N'X1CLC',N'1106013'),
(2026,8,N'XD_TN',N'1106021'),
(2020,8,N'CSHT',N'1098002'),
(2020,8,N'CSHT',N'1098004'),
(2021,8,N'CSHT',N'1098003'),
(2021,8,N'CSHT',N'1098007'),
(2022,8,N'CSHT',N'1098005'),
(2022,8,N'CSHT',N'1098008'),
(2023,8,N'CSHT',N'1098006'),
(2023,8,N'CSHT',N'1098009'),
(2024,8,N'CSHT',N'1098011'),
(2025,8,N'CSHT',N'1098012'),
(2026,8,N'CSHT',N'1098014'),
(2022,8,N'XDTT',N'1115012'),
(2022,8,N'XDTT',N'1115017'),
(2023,8,N'XDTT',N'1115015'),
(2023,8,N'XDTT',N'1115018'),
(2024,8,N'XDTT',N'1115019'),
(2024,8,N'XDTT',N'1115020'),
(2025,8,N'XDTT',N'1115026'),
(2026,8,N'XDTT',N'1115030'),
(2020,8,N'X2',N'1116007'),
(2020,8,N'X2',N'1116010'),
(2021,8,N'X2',N'1116009'),
(2021,8,N'X2',N'1116014'),
(2022,8,N'X2',N'1116012'),
(2022,8,N'X2',N'1116015'),
(2023,8,N'X2',N'1116013'),
(2023,8,N'X2',N'1116016'),
(2024,8,N'X2',N'1116017'),
(2024,8,N'X2',N'1116018'),
(2025,8,N'X2',N'1116019'),
(2026,8,N'X2',N'1116021'),
(2021,8,N'X2_LT',N'1116008'),
(2020,8,N'X3',N'1093022'),
(2020,8,N'X3',N'1093029'),
(2021,8,N'X3',N'1093035'),
(2021,8,N'X3',N'1093025'),
(2021,8,N'X3',N'1093049'),
(2021,8,N'X3',N'1093046'),
(2022,8,N'X3',N'1093040'),
(2022,8,N'X3',N'1093031'),
(2022,8,N'X3',N'1093048'),
(2023,8,N'X3',N'1093033'),
(2023,8,N'X3',N'1093041'),
(2024,8,N'X3',N'1093042'),
(2024,8,N'X3',N'1093043'),
(2025,8,N'X3',N'1093045'),
(2026,8,N'X3',N'1093057'),
(2020,8,N'X3CLC',N'1093021'),
(2020,8,N'X3CLC',N'1093032'),
(2021,8,N'X3CLC',N'1093026'),
(2021,8,N'X3CLC',N'1093050'),
(2021,8,N'X3CLC',N'1093036'),
(2021,8,N'X3CLC',N'1093047'),
(2022,8,N'BIM',N'1093030'),
(2022,8,N'BIM',N'1095007'),
(2022,8,N'BIM',N'1095001'),
(2023,8,N'BIM',N'1093034'),
(2023,8,N'BIM',N'1095002'),
(2024,8,N'BIM',N'1095005'),
(2024,8,N'BIM',N'1093039'),
(2024,8,N'BIM',N'1095003'),
(2025,8,N'BIM',N'1095006'),
(2026,8,N'BIM',N'1095009'),
(2020,8,N'THXD',N'1115009'),
(2020,8,N'THXD',N'1115011'),
(2021,8,N'THXD',N'1115010'),
(2021,8,N'THXD',N'1115016'),
(2022,8,N'THXD',N'1115013'),
(2022,8,N'THXD',N'1115021'),
(2023,8,N'THXD',N'1115014'),
(2023,8,N'THXD',N'1115022'),
(2024,8,N'THXD',N'1115023'),
(2024,8,N'THXD',N'1115024'),
(2025,8,N'THXD',N'1115025'),
(2026,8,N'THXD',N'1115029'),
(2020,8,N'X1',N'1106005'),
(2020,8,N'X1',N'1106008'),
(2021,8,N'X1',N'1106006'),
(2021,8,N'X1',N'1106012'),
(2022,8,N'X1',N'1106009'),
(2022,8,N'X1',N'1106014'),
(2023,8,N'X1',N'1106011'),
(2023,8,N'X1',N'1106015'),
(2024,8,N'X1',N'1106016'),
(2024,8,N'X1',N'1106017'),
(2025,8,N'X1',N'1106018'),
(2026,8,N'X1',N'1106020'),
(2025,8,N'XDDS',N'1096001'),
(2026,8,N'XDDS',N'1096002'),
(2020,9,N'KX',N'1183015'),
(2020,9,N'KX',N'1183018'),
(2021,9,N'KX',N'1183016'),
(2021,9,N'KX',N'1183022'),
(2022,9,N'KX',N'1183019'),
(2022,9,N'KX',N'1183024'),
(2023,9,N'KX',N'1183021'),
(2023,9,N'KX',N'1183025'),
(2024,9,N'KX',N'1183026'),
(2024,9,N'KX',N'1183027'),
(2025,9,N'KX',N'1183028'),
(2026,9,N'KX',N'1183029'),
(2020,9,N'KXCLC',N'1183014'),
(2020,9,N'KXCLC',N'1183020'),
(2021,9,N'KXCLC',N'1183017'),
(2021,9,N'KXCLC',N'1183023'),
(2020,9,N'QLCN',N'1182008'),
(2020,9,N'QLCN',N'1182010'),
(2021,9,N'QLCN',N'1182009'),
(2021,9,N'QLCN',N'1182014'),
(2022,9,N'QLCN',N'1182012'),
(2022,9,N'QLCN',N'1182015'),
(2022,9,N'QLCN',N'1182019'),
(2023,9,N'QLCN',N'1182013'),
(2023,9,N'QLCN',N'1182016'),
(2023,9,N'QLCN',N'1182021'),
(2024,9,N'QLCN',N'1182017'),
(2024,9,N'QLCN',N'1182018'),
(2025,9,N'QLCN',N'1182020'),
(2026,9,N'QLCN',N'1182022'),
(2020,10,N'KT',N'1211010'),
(2021,10,N'KT',N'1211011'),
(2022,10,N'KT',N'1211013'),
(2023,10,N'KT',N'1211014'),
(2024,10,N'KT',N'1211015'),
(2025,10,N'KT',N'1211016'),
(2026,10,N'KT',N'1211017'),
(2020,10,N'KTCLC',N'1211009'),
(2021,10,N'KTCLC',N'1211012');

DECLARE @people table(n int primary key,student bigint unique,externalId nvarchar(128) unique,login nvarchar(64),mssv nvarchar(64));
DECLARE @offers table(n int primary key, sponsor nvarchar(200),title nvarchar(200),amount int,criteria nvarchar(500));
INSERT @offers VALUES
(1,N'[DEMO] Quỹ Tiếp bước',N'[DEMO] Tiếp sức đến trường',5000000,N'Ưu tiên sinh viên vượt khó, có kế hoạch học tập rõ ràng.'),
(2,N'[DEMO] Quỹ Sáng tạo',N'[DEMO] Kỹ sư tương lai',8000000,N'Ưu tiên sinh viên tham gia dự án kỹ thuật.'),
(3,N'[DEMO] Quỹ Sáng tạo',N'[DEMO] Nghiên cứu sinh viên',12000000,N'Ưu tiên thành tích nghiên cứu và hoạt động học thuật.'),
(4,N'[DEMO] Cộng đồng xanh',N'[DEMO] Đồng hành vì cộng đồng',3000000,N'Ưu tiên hoạt động tình nguyện và điểm rèn luyện tốt.'),
(5,N'[DEMO] Quỹ Tiếp bước',N'[DEMO] Nữ sinh công nghệ',6000000,N'Bản nháp để kiểm thử chỉnh sửa và đăng thông báo.');
DECLARE @formCode varchar(64)='bm_hb_demo_dev_v1', @form bigint,
 @year int=YEAR(DATEADD(month,-8,SWITCHOFFSET(@now,'+07:00')));
BEGIN TRY
 BEGIN TRAN;
 EXEC @lock=sys.sp_getapplock @Resource=N'hocbong:demo-dev-v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
 IF @lock<0 THROW 52003,N'Seed đang chạy ở kết nối khác.',1;
 EXEC @lock=sys.sp_getapplock @Resource=N'hocbong:configured-groups:1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
 IF @lock<0 THROW 52004,N'Danh mục nhóm đang được chỉnh sửa.',1;
 SELECT m.*,c.id programme,k.id cohort,h.ma semester,
 CASE WHEN h.id IS NULL OR h.dang_hien_dien_nguon<>1 OR h.ma IS NULL OR LEN(h.ma)<>4 OR LEFT(h.ma,2)<>RIGHT(CONVERT(varchar(4),m.yr),2) OR RIGHT(h.ma,2) NOT IN('10','20','21') THEN 0 ELSE 1 END usable
 INTO #hb_demo_map FROM @map m
 JOIN dbo.chuong_trinh_dao_tao c ON c.ma=m.code AND c.dang_hien_dien_nguon=1 AND c.khoa_quan_ly_id=m.faculty AND dbo.fn_hb_programme_start_year(c.bat_dau_nguon)=m.yr
 JOIN dbo.khoa_hoc k ON TRY_CONVERT(int,k.nam_tuyen_sinh_nguon)=m.yr AND k.dang_hien_dien_nguon=1
 JOIN dbo.don_vi d ON d.id=m.faculty AND d.dang_hien_dien_nguon=1
 LEFT JOIN dbo.hoc_ky h ON h.id=c.hoc_ky_bat_dau_id;
 IF (SELECT COUNT(*) FROM #hb_demo_map)<>572 OR (SELECT COUNT(DISTINCT code) FROM #hb_demo_map)<>572
  THROW 52005,N'Danh mục nguồn đã thay đổi. Đối chiếu lại 572 mã K20–K26 trước khi chạy.',1;
 SELECT code,grp,yr,N'Thiếu/sai học kỳ bắt đầu, chưa thêm' reason FROM #hb_demo_map WHERE usable=0;
 SELECT DISTINCT cohort,faculty,grp INTO #hb_demo_groups FROM #hb_demo_map WHERE usable=1;
 IF (SELECT COUNT(*) FROM #hb_demo_groups)<>301 THROW 52006,N'Số nhóm dự kiến thay đổi.',1;
 IF EXISTS(SELECT 1 FROM #hb_demo_map m JOIN dbo.hb_nhom_ctdt_thanh_vien v ON v.chuong_trinh_dao_tao_id=m.programme
 JOIN dbo.hb_nhom_ctdt g ON g.id=v.nhom_ctdt_id WHERE g.da_xoa=1 OR g.khoa_hoc_id<>m.cohort OR ISNULL(g.don_vi_id,-1)<>m.faculty OR g.ten<>m.grp)
 THROW 52007,N'Có thành viên đã thuộc nhóm khác. Không di chuyển CTĐT.',1;
 SELECT @form=id FROM dbo.hb_form_phien_ban WHERE ma_form=@formCode AND phien_ban=1;
 IF @form IS NOT NULL
 BEGIN
  SELECT N'Đã có biểu mẫu seed. Không ghi đè dữ liệu hoặc đặt lại mật khẩu.' info,@form formId;
  SELECT t.id,t.ten_hb,t.trang_thai,COUNT(a.id) so_ho_so FROM dbo.hbtt_thong_bao t LEFT JOIN dbo.hbtt_ho_so a ON a.thong_bao_tt_id=t.id WHERE t.form_id=@form GROUP BY t.id,t.ten_hb,t.trang_thai;
  ROLLBACK; RETURN;
 END;
 -- Chọn 15 SV có học vụ kỳ 2520, ưu tiên có ĐTB kỳ 2610, trải đều khoa.
 ;WITH candidates AS (
 SELECT s.id,s.ma_dinh_danh_ben_ngoai ext,s.mssv,s.khoa_quan_ly_hien_tai_id faculty,
 CASE WHEN EXISTS(SELECT 1 FROM dbo.du_lieu_hoc_vu_dong_bo v JOIN dbo.hoc_ky h ON h.id=v.hoc_ky_id WHERE h.ma='2610' AND v.sinh_vien_id=s.id AND TRY_CONVERT(decimal(9,3),v.diem_tb_hoc_tap_he_10)>0) THEN 0 ELSE 1 END priority
 FROM dbo.sinh_vien s JOIN dbo.khoa_hoc k ON k.id=s.khoa_hoc_hien_tai_id
 WHERE k.ma IN ('K23','K24','K25') AND s.dang_hien_dien_nguon=1 AND s.thoi_diem_xoa IS NULL AND s.nguoi_dung_id IS NULL
 AND s.he_thong_nguon_id=1 AND LEN(s.ma_dinh_danh_ben_ngoai) BETWEEN 1 AND 128 AND LEN(s.mssv) BETWEEN 1 AND 64
 AND s.lop_hien_tai_id IS NOT NULL AND s.ho_ten IS NOT NULL AND s.chuong_trinh_hien_tai_id IS NOT NULL
 AND NOT EXISTS(SELECT 1 FROM dbo.LienKetHoSo l WHERE l.LoaiHoSo='student' AND l.DinhDanhNguon=s.ma_dinh_danh_ben_ngoai COLLATE Latin1_General_100_BIN2)
 AND NOT EXISTS(SELECT 1 FROM dbo.TaiKhoan t WHERE t.TenDangNhapChuanHoa=s.mssv COLLATE Latin1_General_100_BIN2)
 AND EXISTS (SELECT 1 FROM dbo.du_lieu_hoc_vu_dong_bo v JOIN dbo.hoc_ky h ON h.id=v.hoc_ky_id WHERE v.sinh_vien_id=s.id AND h.ma='2520'
 AND TRY_CONVERT(decimal(9,3),v.diem_tb_hoc_tap_he_10) BETWEEN 5 AND 10 AND TRY_CONVERT(decimal(9,3),v.diem_ren_luyen_nguon) BETWEEN 50 AND 100)
 ), ranked AS (SELECT *,ROW_NUMBER() OVER(PARTITION BY faculty ORDER BY priority,id) rn FROM candidates),
 picked AS (SELECT *,ROW_NUMBER() OVER(ORDER BY rn,priority,id) n FROM ranked)
 INSERT @people SELECT n,id,ext,CONCAT('demo.hb.',RIGHT(CONCAT('0',n),2)),mssv FROM picked WHERE n<=15;
 IF @@ROWCOUNT<>15 THROW 52008,N'Không đủ 15 hồ sơ chưa liên kết.',1;
 DECLARE @fingerprint varchar(64)=CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM @people ORDER BY n FOR JSON PATH)),2);
 SELECT p.login,p.mssv,s.ho_ten,k.ma khoa,d.ten don_vi FROM @people p JOIN dbo.sinh_vien s ON s.id=p.student JOIN dbo.khoa_hoc k ON k.id=s.khoa_hoc_hien_tai_id LEFT JOIN dbo.don_vi d ON d.id=s.khoa_quan_ly_hien_tai_id ORDER BY p.n;
 SELECT @fingerprint AS approved,COUNT(*) AS nhom_du_kien FROM #hb_demo_groups;
 SELECT * FROM @offers;
 IF @apply=0 BEGIN ROLLBACK; RETURN; END;
 IF ISNULL(@approved,'')<>@fingerprint OR (SELECT COUNT(*) FROM @passwords)<>15 THROW 52009,N'Chưa chốt đúng 15 SV hoặc chưa sinh mật khẩu.',1;
 IF EXISTS(SELECT 1 FROM @people p JOIN dbo.TaiKhoan t WITH(UPDLOCK,HOLDLOCK) ON t.TenDangNhapChuanHoa=p.login COLLATE Latin1_General_100_BIN2)
 OR EXISTS(SELECT 1 FROM @people p JOIN dbo.nguoi_dung u ON u.dia_chi_email=p.login+N'@example.invalid')
 OR EXISTS(SELECT 1 FROM @offers o JOIN dbo.hbtt_thong_bao t ON t.ten_hb=o.title)
 OR EXISTS(SELECT 1 FROM @offers o JOIN dbo.hbtt_nha_tai_tro t ON t.ten=o.sponsor)
 THROW 52010,N'Trùng định danh DEMO. Không dùng lại tài khoản hoặc thông báo khác.',1;
 DECLARE @new table(id bigint primary key,cohort bigint,faculty bigint,grp nvarchar(64));
 INSERT dbo.hb_nhom_ctdt(ten,khoa_hoc_id,don_vi_id,nguoi_tao_id,tao_luc,sua_luc,request_id,request_hash)
 OUTPUT inserted.id,inserted.khoa_hoc_id,inserted.don_vi_id,inserted.ten INTO @new
 SELECT g.grp,g.cohort,g.faculty,@actor,@now,@now,NEWID(),
 REPLACE(REPLACE(LEFT(CAST('' AS xml).value('xs:base64Binary(sql:column("b.digest"))','varchar(44)'),43),'+','-'),'/','_')
 FROM #hb_demo_groups g CROSS APPLY(SELECT HASHBYTES('SHA2_256',CONCAT('demo-v1:',g.cohort,':',g.faculty,':',g.grp)) digest)b
 WHERE NOT EXISTS(SELECT 1 FROM dbo.hb_nhom_ctdt x WHERE x.da_xoa=0 AND x.ten=g.grp AND x.don_vi_id=g.faculty AND x.khoa_hoc_id=g.cohort);
 INSERT dbo.hb_nhom_ctdt_thanh_vien(chuong_trinh_dao_tao_id,nhom_ctdt_id)
 SELECT m.programme,g.id FROM #hb_demo_map m JOIN @new g ON m.cohort=g.cohort AND m.faculty=g.faculty AND m.grp=g.grp WHERE m.usable=1;
 IF EXISTS(SELECT 1 FROM #hb_demo_map m WHERE usable=1 AND NOT EXISTS(SELECT 1 FROM dbo.hb_nhom_ctdt_thanh_vien v WHERE v.chuong_trinh_dao_tao_id=m.programme))
 THROW 52011,N'Nhóm đã có bị thiếu thành viên. Seed không tự sửa nhóm cũ.',1;
 -- Chỉ bổ sung số dư của các nhóm mới dành cho đợt mẫu, không viết vào nhóm cũ.
 INSERT dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nhom_ctdt_id,so_du_ky_truoc,can_cu_so_du)
 SELECT h.id,g.cohort,g.id,CASE g.grp WHEN 'KTMT' THEN -500000 WHEN 'H2' THEN 0 ELSE 1500000 END,
 (SELECT CONVERT(varchar(33),CONVERT(datetime2,@now),126)+'Z' [at],LOWER(CONVERT(varchar(36),NEWID())) requestId,CONVERT(varchar(20),@actor) actorId,'GROUP_CREATION' kind FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
 FROM @new g JOIN dbo.khoa_hoc k ON k.id=g.cohort CROSS JOIN dbo.hoc_ky h
 WHERE k.ma IN ('K23','K24') AND g.grp IN ('KTMT','H2','C1','CDT','D','QLCN') AND h.ma IN ('2510','2520') AND h.dang_hien_dien_nguon=1;

 DECLARE @i int=1,@student bigint,@ext nvarchar(128),@login nvarchar(64),@uid bigint,@account uniqueidentifier,@audit bigint,@event uniqueidentifier;
 WHILE @i<=15
 BEGIN
  SELECT @student=student,@ext=externalId,@login=login FROM @people WHERE n=@i;
  SET @account=NEWID(); SET @event=NEWID();
  IF EXISTS(SELECT 1 FROM dbo.LienKetHoSo WITH(UPDLOCK,HOLDLOCK) WHERE LoaiHoSo='student' AND DinhDanhNguon=@ext)
   THROW 52012,N'Hồ sơ đã có liên kết.',1;
  INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash)
   SELECT @account,@login,@login,encoded FROM @passwords WHERE n=@i;
  INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(@account,@role);
  INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo,VaiTroID)
  VALUES(NEWID(),@event,'migration',@account,'ACCOUNT_CREATED',N'[DEMO] HB DEV v1',NULL),
        (NEWID(),@event,'migration',@account,'ACCOUNT_ROLE_GRANTED',N'[DEMO] CTSV_USER',@role);
  INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo)
   VALUES(NEWID(),@event,'migration',@account,'ACCOUNT_LINKS_CHANGED',N'[DEMO] HB DEV v1');
  SET @audit=SCOPE_IDENTITY();
  INSERT dbo.LienKetHoSo(TaiKhoanID,HeThongNguon,LoaiHoSo,DinhDanhNguon,TaoLuc,XacMinhLuc,CanCuXacMinh,NhatKyTaoID)
   VALUES(@account,N'DEV-SIS-SYNC','student',@ext,@now,@now,N'[DEMO] HB DEV v1',@audit);
  INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong)
   SELECT @login+N'@example.invalid',ho_ten,1 FROM dbo.sinh_vien WHERE id=@student;
  SET @uid=SCOPE_IDENTITY();
  INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh)
   VALUES(@uid,@issuer,LOWER(CONVERT(nvarchar(36),@account)),@now);
  UPDATE dbo.sinh_vien SET nguoi_dung_id=@uid WHERE id=@student AND nguoi_dung_id IS NULL AND thoi_diem_xoa IS NULL
   AND ma_dinh_danh_ben_ngoai=@ext AND dang_hien_dien_nguon=1 AND he_thong_nguon_id=1;
  IF @@ROWCOUNT<>1 THROW 52013,N'Liên kết sinh viên thay đổi, hủy toàn bộ.',1;
  SET @i+=1;
 END;
 INSERT dbo.hb_form_phien_ban(ma_form,loai_form,ten,phien_ban,trang_thai,dinh_nghia_truong_json,quy_tac_kiem_tra_json,nguoi_tao_id,tao_luc,sua_luc)
 VALUES(@formCode,'TAI_TRO_HO_SO',N'[DEMO] Đơn đăng ký học bổng và minh chứng',1,'NHAP',
 N'{"schemaVersion":1,"fields":[{"code":"ly_do","label":"Lý do đăng ký","type":"TEXTAREA","required":true,"help":"Mô tả ngắn gọn mục tiêu học tập.","options":[]},{"code":"minh_chung","label":"Minh chứng PDF","type":"FILE","required":true,"help":"Chỉ dùng tệp mẫu đã ẩn thông tin cá nhân.","options":[]}]}',
 N'{"schemaVersion":1,"fields":{"ly_do":{"maxLength":1000},"minh_chung":{"maxFiles":2}}}',@actor,@now,@now);
 SET @form=SCOPE_IDENTITY();
 UPDATE dbo.hb_form_phien_ban SET trang_thai='PHAT_HANH',nguoi_phat_hanh_id=@actor,phat_hanh_luc=@now WHERE id=@form;
 INSERT dbo.hbtt_nha_tai_tro(ten,thong_tin_lien_he,dang_su_dung,nguoi_tao_id,tao_luc,sua_luc)
 SELECT DISTINCT sponsor,N'demo@example.invalid',1,@actor,@now,@now FROM @offers;
 INSERT dbo.hbtt_thong_bao(nha_tai_tro_id,ten_nha_tai_tro,ten_hb,noi_dung,dieu_kien_json,nam_hoc,gia_tri_hb,nguong_loc_trung,form_id,mo_nhan_luc,han_nop_luc,trang_thai,dang_luc,nguoi_tao_id,tao_luc,sua_luc)
 SELECT s.id,o.sponsor,o.title,CONCAT(o.title,N' — Chỉ dùng để thử nghiệm trên DEV. Nộp đơn kèm minh chứng PDF.'),
 (SELECT 1 schemaVersion,o.criteria [text] FOR JSON PATH,WITHOUT_ARRAY_WRAPPER),
 CONCAT(@year,'-',@year+1),o.amount,10000000,@form,@now,DATEADD(day,60,@now),
 CASE WHEN o.n=5 THEN 'NHAP' ELSE 'DANG_HIEN' END,CASE WHEN o.n<>5 THEN @now END,@actor,@now,@now
 FROM @offers o JOIN dbo.hbtt_nha_tai_tro s ON s.ten=o.sponsor;
 IF @@ROWCOUNT<>5 THROW 52014,N'Số lượng thông báo sai.',1;
 DROP TABLE #hb_demo_map,#hb_demo_groups;
 COMMIT;
 SELECT COUNT(*) nhom_moi FROM @new;
 SELECT id,ten_hb,trang_thai FROM dbo.hbtt_thong_bao WHERE form_id=@form;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK;
 THROW;
END CATCH;

