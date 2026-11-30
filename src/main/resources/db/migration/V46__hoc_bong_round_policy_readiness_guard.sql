-- Complete the rule-format side of V44's readiness guard without rewriting applied scripts.
CREATE TRIGGER dbo.tr_kkht_round_policy_readiness ON dbo.kkht_dot_xet
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_phien_ban_quy_tac p WITH(HOLDLOCK) ON p.id=i.quy_tac_id
        WHERE i.phien_ban_dau_vao=0 AND p.dinh_dang_quy_tac=2)
        THROW 51953,N'Rule format2 requires complete programme inputs before it is assigned.',1;
END;
GO
