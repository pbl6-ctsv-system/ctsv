package pbl6.ctsv.hocbong.kkht.xet.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** Receipt and immutable accepted context. Lifecycle updates only through repository CAS. */
@Entity @Table(name="kkht_lan_xet",schema="dbo")
public class LanXet {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) @Column(name="id",nullable=false) private Long id;
    @Column(name="dot_xet_id",nullable=false) private Long dotXetId;
    @Column(name="hoc_ky_id",nullable=false) private Long hocKyId;
    @Column(name="lan_chay",nullable=false) private int lanChay;
    @JdbcTypeCode(SqlTypes.UUID) @Column(name="request_id",nullable=false,columnDefinition="uniqueidentifier") private UUID requestId;
    @Column(name="request_hash",nullable=false,length=43) private String requestHash;
    @Column(name="contract_version",nullable=false,length=32) private String contractVersion;
    @Column(name="nguoi_chay_id",nullable=false) private Long nguoiChayId;
    @Column(name="vai_tro_chay_id",nullable=false) private Long vaiTroChayId;
    @Nationalized @Column(name="accepted_issuer",nullable=false,length=512) private String acceptedIssuer;
    @JdbcTypeCode(SqlTypes.UUID) @Column(name="accepted_account_id",nullable=false,columnDefinition="uniqueidentifier") private UUID acceptedAccountId;
    @Column(name="accepted_token_version",nullable=false) private long acceptedTokenVersion;
    @Column(name="pham_vi_id",nullable=false) private Long phamViId;
    @Column(name="input_revision",nullable=false) private int inputRevision;
    @Column(name="quy_tac_id",nullable=false) private Long quyTacId;
    @Nationalized @Column(name="cau_hinh_ap_dung_json",nullable=false,columnDefinition="nvarchar(max)") private String cauHinhJson;
    @Column(name="context_revision",nullable=false,length=43) private String contextRevision;
    @Column(name="source_revision",nullable=false,length=43) private String sourceRevision;
    @Column(name="fund_revision",nullable=false,length=43) private String fundRevision;
    @Nationalized @Column(name="can_cu_du_lieu",nullable=false,columnDefinition="nvarchar(max)") private String canCuDuLieu;
    @Column(name="pipeline_version",nullable=false,length=64) private String pipelineVersion;
    @Column(name="manifest_version",nullable=false) private int manifestVersion;
    @Nationalized @Column(name="retry_policy_json",nullable=false,length=512) private String retryPolicyJson;
    @Column(name="max_attempts",nullable=false) private int maxAttempts;
    @Column(name="trang_thai",nullable=false,length=16) private String trangThai;
    @Column(name="phase",nullable=false,length=32) private String phase;
    @Column(name="dang_hoat_dong",nullable=false) private boolean dangHoatDong;
    @Column(name="attempt",nullable=false) private int attempt;
    @Column(name="generation",nullable=false) private long generation;
    @JdbcTypeCode(SqlTypes.UUID) @Column(name="worker_owner",nullable=true,columnDefinition="uniqueidentifier") private UUID workerOwner;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="lease_until",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime leaseUntil;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="heartbeat_at",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime heartbeatAt;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="next_retry_at",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime nextRetryAt;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="attempt_deadline",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime attemptDeadline;
    @Column(name="processed",nullable=false) private int processed;
    @Column(name="total",nullable=false) private int total;
    @Column(name="published_generation",nullable=true) private Long publishedGeneration;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="completed_at",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime completedAt;
    @Column(name="result_hash",nullable=true,length=43) private String resultHash;
    @Nationalized @Column(name="ket_qua_cong_bo_json",columnDefinition="nvarchar(max)") private String ketQuaCongBoJson;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="requested_at",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime requestedAt;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="started_at",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime startedAt;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="updated_at",nullable=false,columnDefinition="datetimeoffset(7)") private OffsetDateTime updatedAt;
    @TimeZoneStorage(TimeZoneStorageType.NATIVE) @Column(name="terminal_at",nullable=true,columnDefinition="datetimeoffset(7)") private OffsetDateTime terminalAt;
    @Column(name="last_error_code",nullable=true,length=64) private String lastErrorCode;
    @Nationalized @Column(name="last_error_message",nullable=true,length=256) private String lastErrorMessage;
    @Column(name="retryable",nullable=false) private boolean retryable;
    @Nationalized @Column(name="attempt_history_json",nullable=false,columnDefinition="nvarchar(max)") private String attemptHistoryJson;
    @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",nullable=false,length=8,insertable=false,updatable=false) private byte[] phienBan;
    public LanXet() {}
    public Long getId(){return id;}
    public Long getDotXetId(){return dotXetId;}
    public void setDotXetId(Long value){dotXetId=value;}
    public Long getHocKyId(){return hocKyId;}
    public void setHocKyId(Long value){hocKyId=value;}
    public int getLanChay(){return lanChay;}
    public void setLanChay(int value){lanChay=value;}
    public UUID getRequestId(){return requestId;}
    public void setRequestId(UUID value){requestId=value;}
    public String getRequestHash(){return requestHash;}
    public void setRequestHash(String value){requestHash=value;}
    public String getContractVersion(){return contractVersion;}
    public void setContractVersion(String value){contractVersion=value;}
    public Long getNguoiChayId(){return nguoiChayId;}
    public void setNguoiChayId(Long value){nguoiChayId=value;}
    public Long getVaiTroChayId(){return vaiTroChayId;}
    public void setVaiTroChayId(Long value){vaiTroChayId=value;}
    public String getAcceptedIssuer(){return acceptedIssuer;}
    public void setAcceptedIssuer(String value){acceptedIssuer=value;}
    public UUID getAcceptedAccountId(){return acceptedAccountId;}
    public void setAcceptedAccountId(UUID value){acceptedAccountId=value;}
    public long getAcceptedTokenVersion(){return acceptedTokenVersion;}
    public void setAcceptedTokenVersion(long value){acceptedTokenVersion=value;}
    public Long getPhamViId(){return phamViId;}
    public void setPhamViId(Long value){phamViId=value;}
    public int getInputRevision(){return inputRevision;}
    public void setInputRevision(int value){inputRevision=value;}
    public Long getQuyTacId(){return quyTacId;}
    public void setQuyTacId(Long value){quyTacId=value;}
    public String getCauHinhJson(){return cauHinhJson;}
    public void setCauHinhJson(String value){cauHinhJson=value;}
    public String getContextRevision(){return contextRevision;}
    public void setContextRevision(String value){contextRevision=value;}
    public String getSourceRevision(){return sourceRevision;}
    public void setSourceRevision(String value){sourceRevision=value;}
    public String getFundRevision(){return fundRevision;}
    public void setFundRevision(String value){fundRevision=value;}
    public String getCanCuDuLieu(){return canCuDuLieu;}
    public void setCanCuDuLieu(String value){canCuDuLieu=value;}
    public String getPipelineVersion(){return pipelineVersion;}
    public void setPipelineVersion(String value){pipelineVersion=value;}
    public int getManifestVersion(){return manifestVersion;}
    public void setManifestVersion(int value){manifestVersion=value;}
    public String getRetryPolicyJson(){return retryPolicyJson;}
    public void setRetryPolicyJson(String value){retryPolicyJson=value;}
    public int getMaxAttempts(){return maxAttempts;}
    public void setMaxAttempts(int value){maxAttempts=value;}
    public String getTrangThai(){return trangThai;}
    public void setTrangThai(String value){trangThai=value;}
    public String getPhase(){return phase;}
    public void setPhase(String value){phase=value;}
    public boolean getDangHoatDong(){return dangHoatDong;}
    public void setDangHoatDong(boolean value){dangHoatDong=value;}
    public int getAttempt(){return attempt;}
    public void setAttempt(int value){attempt=value;}
    public long getGeneration(){return generation;}
    public void setGeneration(long value){generation=value;}
    public UUID getWorkerOwner(){return workerOwner;}
    public void setWorkerOwner(UUID value){workerOwner=value;}
    public OffsetDateTime getLeaseUntil(){return leaseUntil;}
    public void setLeaseUntil(OffsetDateTime value){leaseUntil=value;}
    public OffsetDateTime getHeartbeatAt(){return heartbeatAt;}
    public void setHeartbeatAt(OffsetDateTime value){heartbeatAt=value;}
    public OffsetDateTime getNextRetryAt(){return nextRetryAt;}
    public void setNextRetryAt(OffsetDateTime value){nextRetryAt=value;}
    public OffsetDateTime getAttemptDeadline(){return attemptDeadline;}
    public void setAttemptDeadline(OffsetDateTime value){attemptDeadline=value;}
    public int getProcessed(){return processed;}
    public void setProcessed(int value){processed=value;}
    public int getTotal(){return total;}
    public void setTotal(int value){total=value;}
    public Long getPublishedGeneration(){return publishedGeneration;}
    public void setPublishedGeneration(Long value){publishedGeneration=value;}
    public OffsetDateTime getCompletedAt(){return completedAt;}
    public void setCompletedAt(OffsetDateTime value){completedAt=value;}
    public String getResultHash(){return resultHash;}
    public String getKetQuaCongBoJson(){return ketQuaCongBoJson;}
    public void setResultHash(String value){resultHash=value;}
    public OffsetDateTime getRequestedAt(){return requestedAt;}
    public void setRequestedAt(OffsetDateTime value){requestedAt=value;}
    public OffsetDateTime getStartedAt(){return startedAt;}
    public void setStartedAt(OffsetDateTime value){startedAt=value;}
    public OffsetDateTime getUpdatedAt(){return updatedAt;}
    public void setUpdatedAt(OffsetDateTime value){updatedAt=value;}
    public OffsetDateTime getTerminalAt(){return terminalAt;}
    public void setTerminalAt(OffsetDateTime value){terminalAt=value;}
    public String getLastErrorCode(){return lastErrorCode;}
    public void setLastErrorCode(String value){lastErrorCode=value;}
    public String getLastErrorMessage(){return lastErrorMessage;}
    public void setLastErrorMessage(String value){lastErrorMessage=value;}
    public boolean getRetryable(){return retryable;}
    public void setRetryable(boolean value){retryable=value;}
    public String getAttemptHistoryJson(){return attemptHistoryJson;}
    public void setAttemptHistoryJson(String value){attemptHistoryJson=value;}
    public byte[] getPhienBan(){return phienBan==null?null:phienBan.clone();}
}
