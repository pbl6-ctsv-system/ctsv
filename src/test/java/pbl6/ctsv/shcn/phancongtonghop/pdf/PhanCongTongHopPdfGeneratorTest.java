package pbl6.ctsv.shcn.phancongtonghop.pdf;

import java.time.Instant;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.DongTongHopLopDTO;
import static org.assertj.core.api.Assertions.*;

class PhanCongTongHopPdfGeneratorTest {
    @Test void administrativeColumnsAndSignatureStayWithinPageAndLeaveStampSpace()throws Exception{
        var rows=List.of(new DongTongHopLopDTO("1","A","Khoa Công nghệ thông tin","26T_Nhat_01","Lớp 1","SECRET-CODE","Trần Nguyễn Văn An",null),new DongTongHopLopDTO("2","B","Khoa Cơ khí","26CK2","Lớp 2","SECRET-CODE2","Nguyễn Thị Bình",null));
        var bytes=new PhanCongTongHopPdfGenerator().render(new PhanCongTongHopPdfGenerator.Spec("2026-2027",1,Instant.parse("2026-12-03T02:00:00Z"),rows,"2610"));
        var output=java.nio.file.Path.of("target/shcn-consolidated-pdf-review.pdf");java.nio.file.Files.write(output,bytes);
        try(var doc=Loader.loadPDF(bytes)){
            final boolean[] signature={false};
            var stripper=new PDFTextStripper(){@Override protected void writeString(String text,List<org.apache.pdfbox.text.TextPosition> positions)throws java.io.IOException{
                for(var p:positions){assertThat(p.getXDirAdj()).isGreaterThanOrEqualTo(44);assertThat(p.getXDirAdj()+p.getWidthDirAdj()).isLessThanOrEqualTo(552);assertThat(p.getYDirAdj()).isLessThan(795);}
                if(text.contains("PHÓ HIỆU TRƯỞNG")){signature[0]=true;assertThat(positions.getFirst().getXDirAdj()).isGreaterThan(300);assertThat(positions.getFirst().getYDirAdj()+110).isLessThan(794);}
                super.writeString(text,positions);
            }};
            assertThat(stripper.getText(doc)).contains("Học kỳ: 2610");assertThat(signature[0]).isTrue();
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(0,110),"png",java.nio.file.Path.of("target/shcn-consolidated-pdf-review.png").toFile());
        }
    }
    @Test void vietnameseFacultyGroupsAndBghSignatureArePresent()throws Exception{
        var rows=List.of(new DongTongHopLopDTO("2","B","Khoa Cơ khí","L2",null,"GV2","Nguyễn Thị Bình","Ghi chú"),new DongTongHopLopDTO("1","A","Khoa Công nghệ thông tin","L1",null,"GV1","Trần Văn An",null));
        byte[] bytes=new PhanCongTongHopPdfGenerator().render(new PhanCongTongHopPdfGenerator.Spec("2026-2027",2,Instant.parse("2026-12-02T18:00:00Z"),rows));
        assertThat(bytes.length).isLessThanOrEqualTo(10*1024*1024);
        try(var doc=Loader.loadPDF(bytes)){String text=new PDFTextStripper().getText(doc);assertThat(text).contains("PHÒNG CÔNG TÁC SINH VIÊN","Kính gửi:","Ban Giám hiệu.","Năm học: 2026-2027","I. Khoa Công nghệ thông tin","II. Khoa Cơ khí","Nguyễn Thị Bình","KT. HIỆU TRƯỞNG","PHÓ HIỆU TRƯỞNG","(Ký và ghi rõ họ tên)","Tổng số lớp: 1","Tổng số lớp toàn trường: 2","ngày 3 tháng 12 năm 2026");assertThat(text.indexOf("L1")).isLessThan(text.indexOf("L2"));assertThat(text).doesNotContain("GV1","GV2","Ghi chú");}
    }
    @Test void longNotesAndLargeFacultyTablesPaginateWithoutLosingContent()throws Exception{
        var rows=new ArrayList<DongTongHopLopDTO>();for(int i=0;i<120;i++)rows.add(new DongTongHopLopDTO(""+i,"A","Khoa A",String.format("L%03d",i),null,"GV","Nguyễn Văn An",i==0?"Nội dung dài ".repeat(250):"Hết dòng "+i));
        var bytes=new PhanCongTongHopPdfGenerator().render(new PhanCongTongHopPdfGenerator.Spec("2026-2027",1,Instant.now(),rows));
        try(var doc=Loader.loadPDF(bytes)){assertThat(doc.getNumberOfPages()).isGreaterThan(2);assertThat(new PDFTextStripper().getText(doc)).contains("L000","L119","Tổng số lớp: 120","Tổng số lớp toàn trường: 120");
            for(int p=1;p<=doc.getNumberOfPages();p++){var stripper=new PDFTextStripper();stripper.setStartPage(p);stripper.setEndPage(p);String text=stripper.getText(doc);if(text.matches("(?s).*L[0-9]{3}.*"))assertThat(text).contains("STT","Họ tên GVCN","Lớp");}
        }
    }
}
