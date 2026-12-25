package pbl6.ctsv.shared.ca;

/** Safe boundary exception: never includes provider bodies, credentials or delivery URLs. */
public final class CaFailure extends RuntimeException {
    private final String code;
    private final int httpStatus;
    private final boolean uncertain;
    private final java.util.UUID document;
    private final boolean tokenFailureBeforePost;

    public CaFailure(String code) { this(code, 0, false); }
    public CaFailure(String code, int httpStatus, boolean uncertain) {
        this(code,httpStatus,uncertain,null);
    }
    public CaFailure(String code, int httpStatus, boolean uncertain,java.util.UUID document) {
        this(code, httpStatus, uncertain, document, false);
    }
    private CaFailure(String code, int httpStatus, boolean uncertain, java.util.UUID document, boolean tokenFailureBeforePost) {
        super(code + (httpStatus == 0 ? "" : " (HTTP " + httpStatus + ")"));
        this.code = code; this.httpStatus = httpStatus; this.uncertain = uncertain;
        this.document=document;
        this.tokenFailureBeforePost = tokenFailureBeforePost;
    }
    static CaFailure beforePost(CaFailure tokenFailure) {
        return new CaFailure(tokenFailure.code(), tokenFailure.httpStatus(), false, null, true);
    }
    /** The HTTP status, if present, belongs to authentication, not the requested POST. */
    public boolean tokenFailureBeforePost() { return tokenFailureBeforePost; }
    public String code() { return code; }
    public int httpStatus() { return httpStatus; }
    public boolean uncertain() { return uncertain; }
    public java.util.UUID document() { return document; }
}
