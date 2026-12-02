package pbl6.ctsv.hocbong.kkht.xet.service;

/** Technical policy, snapshotted on acceptance; never re-read deployment defaults for an existing run. */
public record ChinhSachThuLai(int version,int maxAttempts,int leaseSeconds,int heartbeatSeconds,int deadlineSeconds) {
    public ChinhSachThuLai {
        if(version!=1||maxAttempts<1||maxAttempts>10||leaseSeconds<2||heartbeatSeconds<1||heartbeatSeconds>=leaseSeconds||deadlineSeconds<leaseSeconds)
            throw new IllegalArgumentException("Invalid run retry policy");
    }
    public static ChinhSachThuLai macDinh(){return new ChinhSachThuLai(1,3,120,30,1800);}
    public int choGiay(int attempt){if(attempt<1)throw new IllegalArgumentException("Attempt must be positive");return attempt==1?5:30;}
}
