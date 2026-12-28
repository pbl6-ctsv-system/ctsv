package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.List;

/** Ordered business roles, independent of signing identities. */
public final class KyBienBanPolicy {
    private KyBienBanPolicy() {}
    public static String role(int step) {
        return switch(step) { case 1 -> "cv_ctsv"; case 2 -> "pho_truong_phong"; case 3 -> "pho_hieu_truong"; default -> throw new IllegalArgumentException("step"); };
    }
    public static int next(List<String> states) {
        if(states.size()!=2&&states.size()!=3)throw new IllegalArgumentException("steps");
        for(int i=0;i<states.size();i++)if(!"completed".equals(states.get(i)))return i+1;
        return 0;
    }
    public static boolean resumable(String phase,boolean receipt) {
        return receipt || java.util.Set.of("queued","uploaded").contains(phase);
    }
}
