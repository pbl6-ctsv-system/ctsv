package pbl6.ctsv.auth;
import java.sql.*;import java.util.*;
/** Explicit P12 SYNTHETIC login for the existing signed DEV student's canonical identity. */
class P12PortalAccount {
 public static void main(String[] args)throws Exception{
  String password=System.getenv("P12_DEMO_PASSWORD"),port=System.getenv("P00_SQL_PORT");if(password==null||port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("In-memory password and verified SQL port required");
  String username="p12.portal.synthetic.20261126",issuer="https://127.0.0.1:8443";var credentials=new AuthCredentials();
  try(var c=DriverManager.getConnection("jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;integratedSecurity=true;encrypt=true;trustServerCertificate=true;connectRetryCount=0")){
   try(var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))")){if(!r.next()||!"ctsv_dev".equals(r.getString(1))||!"DEV2022".equals(r.getString(2)))throw new IllegalStateException("Wrong target");}
   c.setAutoCommit(false);
   try(var s=c.createStatement();var r=s.executeQuery("SELECT DISTINCT s.nguoi_dung_id FROM dbo.sinh_vien s JOIN dbo.mghp_dong_qd l ON l.sinh_vien_id=s.id JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id WHERE s.mssv=N'DEMO2511001' AND v.id=9 AND d.ten LIKE N'%SYNTHETIC%'")){
    if(!r.next())throw new IllegalStateException("Expected synthetic signed-source student missing");long user=r.getLong(1);if(user<=0||r.next())throw new IllegalStateException("Ambiguous identity");
    UUID account=null;try(var p=c.prepareStatement("SELECT ID,MatKhauHash FROM dbo.TaiKhoan WITH(UPDLOCK,HOLDLOCK) WHERE TenDangNhapChuanHoa=?")){p.setString(1,username);try(var a=p.executeQuery()){if(a.next()){account=UUID.fromString(a.getString(1));if(!credentials.matches(password,a.getString(2)))throw new IllegalStateException("Existing synthetic account password differs; no reset");}}}
    if(account==null){account=UUID.randomUUID();try(var p=c.prepareStatement("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,ThoiDiemTao,ThoiDiemCapNhat) VALUES(?,?,?,?,SYSUTCDATETIME(),SYSUTCDATETIME())")){p.setString(1,account.toString());p.setString(2,username);p.setString(3,username);p.setString(4,credentials.hash(password));p.executeUpdate();}
     try(var p=c.prepareStatement("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'")){p.setString(1,account.toString());if(p.executeUpdate()!=1)throw new IllegalStateException("Missing CTSV_USER");}
     try(var p=c.prepareStatement("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())")){p.setLong(1,user);p.setString(2,issuer);p.setString(3,account.toString());p.executeUpdate();}
    }else try(var p=c.prepareStatement("SELECT COUNT(*) FROM dbo.dinh_danh_dang_nhap WHERE nguoi_dung_id=? AND ma_nha_cung_cap=? AND ma_chu_the_dang_nhap=?")){p.setLong(1,user);p.setString(2,issuer);p.setString(3,account.toString());try(var a=p.executeQuery()){a.next();if(a.getInt(1)!=1)throw new IllegalStateException("Existing identity differs; no rebind");}}
   }c.commit();System.out.println("P12 SYNTHETIC account ready: "+username+"; existing student DEMO2511001; no elevated permission");
  }
 }
}
