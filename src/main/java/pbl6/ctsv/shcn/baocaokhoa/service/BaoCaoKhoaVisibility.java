package pbl6.ctsv.shcn.baocaokhoa.service;

/** One visibility rule for report content, signing dossiers and private PDF bytes. */
public final class BaoCaoKhoaVisibility {
    private BaoCaoKhoaVisibility() {}
    public static boolean allowed(String state,boolean facultyRead,boolean prepare,boolean specialist) {
        boolean presented="CHO_TRUONG_KHOA_KY".equals(state)||"HOAN_TAT_DA_GUI_CTSV".equals(state);
        return facultyRead&&(prepare||presented)||specialist&&"HOAN_TAT_DA_GUI_CTSV".equals(state);
    }
}
