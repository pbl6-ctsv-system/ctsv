package pbl6.ctsv.hocbong.kkht.kysobienban;

/** Business roles remain separate from sequential positions and trial CA identities. */
public enum KyHoSoPlan {
    MINUTES("ctsv-hocbong-minutes-v1","hb-minutes","minutes-signing",3),
    AWARDS("ctsv-hocbong-awards-v1","hb-awards","awards-signing",2),
    SPONSORED_MINUTES("ctsv-hbtt-minutes-v1","hb-tt-minutes","tt-minutes-signing",2),
    SPONSORED_AWARDS("ctsv-hbtt-awards-v1","hb-tt-awards","tt-awards-signing",2);
    public final String adapter,etag,event;
    public final int size;
    KyHoSoPlan(String adapter,String etag,String event,int size){this.adapter=adapter;this.etag=etag;this.event=event;this.size=size;}
    public boolean sponsored(){return this==SPONSORED_MINUTES||this==SPONSORED_AWARDS;}
    public boolean minutes(){return this==MINUTES||this==SPONSORED_MINUTES;}
    public int roleOrder(int order){if(order<1||order>size)throw new IllegalArgumentException("step");return this==MINUTES?order:this==SPONSORED_MINUTES?(order==1?1:3):order+1;}
    public String role(int order){return KyBienBanPolicy.role(roleOrder(order));}
    public String email(int order){return KyBienBanPolicy.email(roleOrder(order));}
}
