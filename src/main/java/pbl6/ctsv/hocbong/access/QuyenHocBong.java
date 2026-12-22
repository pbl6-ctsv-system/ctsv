package pbl6.ctsv.hocbong.access;

/** Active handlers only; future branch permissions are registered by their owning tasks. */
public final class QuyenHocBong {
    public static final String READ="hocbong.kkht.round.read";
    public static final String CONFIG="hocbong.kkht.config.manage";
    public static final String MANAGE="hocbong.kkht.round.manage";
    public static final String DECISION="hocbong.kkht.decision.manage";
    public static final String CONFIRM="hocbong.kkht.decision.confirm";
    public static final String SIGN="hocbong.kkht.signing.sign";
    public static final String UPLOAD="ctsv.files.uploadDocument";
    private QuyenHocBong() {}
}
