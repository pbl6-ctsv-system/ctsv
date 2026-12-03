-- T05.2/T06.1: derived immutable output only. V72/history/input tables remain unchanged.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
ALTER TABLE dbo.kkht_ket_qua_xet ADD
 dinh_dang_ket_qua int NOT NULL CONSTRAINT df_kkht_result_format DEFAULT(1) WITH VALUES,
 ket_qua_dieu_kien varchar(16) NULL,
 loai_hoc_bong varchar(1) NULL,
 he_so_hoc_phi decimal(19,4) NULL,
 so_tien_chua_lam_tron varchar(80) NULL,
 so_tien_tu_dong decimal(38,0) NULL,
 phan_loai_json nvarchar(max) NULL,
 can_cu_tien_json nvarchar(max) NULL;
GO
ALTER TABLE dbo.kkht_ket_qua_xet WITH CHECK ADD CONSTRAINT ck_kkht_result_derived CHECK(
 (dinh_dang_ket_qua=1 AND ket_qua_dieu_kien IS NULL AND loai_hoc_bong IS NULL AND he_so_hoc_phi IS NULL
  AND so_tien_chua_lam_tron IS NULL AND so_tien_tu_dong IS NULL AND phan_loai_json IS NULL AND can_cu_tien_json IS NULL)
 OR(dinh_dang_ket_qua=2 AND ket_qua_dieu_kien IS NOT NULL AND ket_qua_dieu_kien COLLATE Latin1_General_100_BIN2 IN('DAT','KHONG_DAT','KHONG_XET')
  AND phan_loai_json IS NOT NULL AND ISJSON(phan_loai_json)=1 AND LEFT(LTRIM(phan_loai_json),1)='['
  AND((ket_qua_dieu_kien='KHONG_XET' AND trang_thai='KHONG_XET')
   OR(ket_qua_dieu_kien='KHONG_DAT' AND trang_thai='KHONG_DAT')
   OR(ket_qua_dieu_kien='DAT' AND trang_thai IN('DAT','KHONG_DAT')))
  AND((trang_thai='DAT' AND loai_hoc_bong IS NOT NULL AND loai_hoc_bong COLLATE Latin1_General_100_BIN2 IN('A','B','C')
    AND he_so_hoc_phi IS NOT NULL AND he_so_hoc_phi>0 AND so_tien_chua_lam_tron IS NOT NULL
    AND so_tien_tu_dong IS NOT NULL AND so_tien_tu_dong>=0 AND can_cu_tien_json IS NOT NULL AND ISJSON(can_cu_tien_json)=1)
   OR(trang_thai IN('KHONG_DAT','KHONG_XET') AND loai_hoc_bong IS NULL AND he_so_hoc_phi IS NULL
    AND so_tien_chua_lam_tron IS NULL AND so_tien_tu_dong IS NULL AND can_cu_tien_json IS NULL)))
);
GO
-- An exact decimal28,10 * decimal19,4 may need precision47. Split integer/fraction
-- components; all intermediate integer values fit decimal38. Never let SQL rescale
-- the full product before HALF_UP (0.49999999995 must remain below 0.5).
CREATE FUNCTION dbo.fn_hb_kkht_tien(@hocPhi decimal(28,10),@heSo decimal(19,4))
RETURNS TABLE WITH SCHEMABINDING AS RETURN
 SELECT CONVERT(varchar(80),CONVERT(varchar(38),w.whole)+CASE WHEN w.remainder=0 THEN ''
    ELSE '.'+LEFT(t.fractionText,15-PATINDEX('%[^0]%',REVERSE(t.fractionText))) END) AS chua_lam_tron,
  CONVERT(decimal(38,0),b.baseInt+q.bInt+q.cInt+
    CONVERT(decimal(38,0),((s.fractionNum+50000000000000)-(s.fractionNum+50000000000000)%100000000000000)/100000000000000)) AS tu_dong
 FROM(VALUES(CONVERT(decimal(18,0),FLOOR(@hocPhi)),CONVERT(decimal(15,0),FLOOR(@heSo)))) i(feeInt,factorInt)
 CROSS APPLY(VALUES(CONVERT(decimal(10,0),(@hocPhi-i.feeInt)*10000000000),
    CONVERT(decimal(4,0),(@heSo-i.factorInt)*10000))) f(feeFrac,factorFrac)
 CROSS APPLY(VALUES(CONVERT(decimal(38,0),i.feeInt*i.factorInt),i.feeInt*f.factorFrac,f.feeFrac*i.factorInt,f.feeFrac*f.factorFrac)) b(baseInt,bScaled,cScaled,dScaled)
 CROSS APPLY(VALUES(CONVERT(decimal(38,0),(b.bScaled-b.bScaled%10000)/10000),
    CONVERT(decimal(38,0),(b.cScaled-b.cScaled%10000000000)/10000000000))) q(bInt,cInt)
 CROSS APPLY(VALUES(CONVERT(decimal(38,0),(b.bScaled%10000)*10000000000+(b.cScaled%10000000000)*10000+b.dScaled))) s(fractionNum)
 CROSS APPLY(VALUES(CONVERT(decimal(38,0),b.baseInt+q.bInt+q.cInt+CONVERT(decimal(38,0),(s.fractionNum-s.fractionNum%100000000000000)/100000000000000)),
    CONVERT(decimal(14,0),s.fractionNum%100000000000000))) w(whole,remainder)
 CROSS APPLY(VALUES(RIGHT('00000000000000'+CONVERT(varchar(14),w.remainder),14))) t(fractionText);
GO
CREATE TRIGGER dbo.tr_kkht_result_derived ON dbo.kkht_ket_qua_xet AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 -- A non-evaluated or failed gate has no fabricated level comparisons.
 IF EXISTS(SELECT 1 FROM inserted k WHERE k.dinh_dang_ket_qua=2 AND k.ket_qua_dieu_kien<>'DAT'
   AND EXISTS(SELECT 1 FROM OPENJSON(k.phan_loai_json))) THROW 51975,'DERIVED_OUTPUT_INVALID',1;

 IF EXISTS(SELECT 1 FROM inserted k JOIN dbo.kkht_lan_xet r ON r.id=k.lan_xet_id
  CROSS APPLY(VALUES(
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.tuitionMultiplier')),
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.tuitionMultiplier')),
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.tuitionMultiplier')))) v(a,ad,am,b,bd,bm,c,cd,cm)
  CROSS APPLY(VALUES(CASE WHEN k.diem_tb_hoc_bong>=v.a AND k.diem_ren_luyen>=v.ad THEN 'A'
    WHEN k.diem_tb_hoc_bong>=v.b AND k.diem_ren_luyen>=v.bd THEN 'B'
    WHEN k.diem_tb_hoc_bong>=v.c AND k.diem_ren_luyen>=v.cd THEN 'C' END)) chosen(level)
  WHERE k.dinh_dang_ket_qua=2 AND k.ket_qua_dieu_kien='DAT' AND(
   v.a IS NULL OR v.ad IS NULL OR v.am IS NULL OR v.b IS NULL OR v.bd IS NULL OR v.bm IS NULL
   OR v.c IS NULL OR v.cd IS NULL OR v.cm IS NULL OR k.diem_tb_hoc_bong IS NULL OR k.diem_ren_luyen IS NULL
   OR NOT(v.a>v.b AND v.b>v.c AND v.ad>v.bd AND v.bd>v.cd AND v.am>=v.bm AND v.bm>=v.cm AND v.cm>0)
   OR EXISTS(SELECT k.loai_hoc_bong COLLATE Latin1_General_100_BIN2 EXCEPT SELECT chosen.level COLLATE Latin1_General_100_BIN2)
   OR k.trang_thai<>CASE WHEN chosen.level IS NULL THEN 'KHONG_DAT' ELSE 'DAT' END
   OR(chosen.level IS NOT NULL AND k.he_so_hoc_phi<>CASE chosen.level WHEN 'A' THEN v.am WHEN 'B' THEN v.bm ELSE v.cm END)
   OR(SELECT COUNT(*) FROM OPENJSON(k.phan_loai_json))<>CASE chosen.level WHEN 'A' THEN 1 WHEN 'B' THEN 2 ELSE 3 END
   OR EXISTS(SELECT 1 FROM OPENJSON(k.phan_loai_json) j
    OUTER APPLY OPENJSON(j.[value]) WITH(loai varchar(1),diemHocBongToiThieu nvarchar(128),diemRenLuyenToiThieu int,dat bit) x
    WHERE x.loai IS NULL OR x.loai<>CASE j.[key] WHEN '0' THEN 'A' WHEN '1' THEN 'B' WHEN '2' THEN 'C' ELSE '?' END
     OR x.dat IS NULL OR x.dat<>CASE WHEN x.loai=chosen.level THEN 1 ELSE 0 END
     OR TRY_CONVERT(decimal(4,2),x.diemHocBongToiThieu) IS NULL
     OR TRY_CONVERT(decimal(4,2),x.diemHocBongToiThieu)<>CASE x.loai WHEN 'A' THEN v.a WHEN 'B' THEN v.b ELSE v.c END
     OR x.diemRenLuyenToiThieu IS NULL OR x.diemRenLuyenToiThieu<>CASE x.loai WHEN 'A' THEN v.ad WHEN 'B' THEN v.bd ELSE v.cd END)
  )) THROW 51975,'DERIVED_CLASSIFICATION_INVALID',1;

 IF EXISTS(SELECT 1 FROM inserted k CROSS APPLY dbo.fn_hb_kkht_tien(k.hoc_phi_da_nop,k.he_so_hoc_phi) m
  WHERE k.dinh_dang_ket_qua=2 AND k.trang_thai='DAT' AND(
   m.chua_lam_tron IS NULL OR m.tu_dong IS NULL OR k.so_tien_tu_dong<>m.tu_dong
   OR k.so_tien_chua_lam_tron COLLATE Latin1_General_100_BIN2<>m.chua_lam_tron COLLATE Latin1_General_100_BIN2
   OR DATALENGTH(k.so_tien_chua_lam_tron)<>DATALENGTH(m.chua_lam_tron)
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.formula'),'') COLLATE Latin1_General_100_BIN2<>'ACTUAL_PAID_TUITION'
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.rounding'),'') COLLATE Latin1_General_100_BIN2<>'HALF_UP'
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.stage'),'') COLLATE Latin1_General_100_BIN2<>'FINAL_AMOUNT'
   OR ISNULL(TRY_CONVERT(int,JSON_VALUE(k.can_cu_tien_json,'$.scale')),-1)<>0
   OR TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition')) IS NULL
   OR TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition'))<>k.hoc_phi_da_nop
   OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier')) IS NULL
   OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier'))<>k.he_so_hoc_phi
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.unrounded'),'') COLLATE Latin1_General_100_BIN2<>m.chua_lam_tron COLLATE Latin1_General_100_BIN2
   OR ISNULL(DATALENGTH(JSON_VALUE(k.can_cu_tien_json,'$.unrounded')),-1)<>2*DATALENGTH(m.chua_lam_tron)
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.rounded'),'') COLLATE Latin1_General_100_BIN2<>CONVERT(varchar(38),m.tu_dong) COLLATE Latin1_General_100_BIN2
   OR ISNULL(DATALENGTH(JSON_VALUE(k.can_cu_tien_json,'$.rounded')),-1)<>2*DATALENGTH(CONVERT(varchar(38),m.tu_dong))
  )) THROW 51975,'DERIVED_AMOUNT_INVALID',1;
END;
