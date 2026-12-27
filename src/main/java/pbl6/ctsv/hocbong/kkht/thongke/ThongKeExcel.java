package pbl6.ctsv.hocbong.kkht.thongke;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

/** A read-only workbook from the same detached aggregate as the statistics screen. */
public final class ThongKeExcel {
    public static final String MEDIA="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public record Order(String column,String direction) {
        public Order {
            if(column==null&&direction!=null||column!=null&&(!COLUMNS.contains(column)||!Set.of("asc","desc").contains(direction==null?"":direction)))throw HocBongFailure.invalid("sort");
        }
    }
    private static final List<String> COLUMNS=List.of("recipients","awards","amount","openingBalance","tuitionPaid","generatedFund","budget","grantedAmount","remaining");
    private static final String[] HEADINGS={"Năm học","Học kỳ","Đợt","Nhóm CTĐT","SV được cấp","Lượt cấp","Tiền cấp theo bộ lọc","Số dư đầu kỳ","Thực nộp tính quỹ","Quỹ phát sinh","Ngân sách nhóm","Tiền cấp toàn nhóm","Còn lại toàn nhóm"};
    private static String amount(GroupReport row,String key) {
        return switch(key){
            case "recipients"->""+row.counts().recipientCount();case "awards"->""+row.counts().awardCount();case "amount"->row.counts().finalAmount();
            case "openingBalance"->row.funds().openingBalance();case "tuitionPaid"->row.funds().tuitionPaid();case "generatedFund"->row.funds().generatedFund();
            case "budget"->row.funds().budget();case "grantedAmount"->row.funds().grantedAmount();case "remaining"->row.funds().remaining();default->throw HocBongFailure.invalid("sort");
        };
    }
    public byte[] render(Report report,Order order)throws IOException {
        var rows=new ArrayList<>(report.groups());
        if(order.column()!=null){Comparator<GroupReport> compare=Comparator.comparing(g->new BigDecimal(amount(g,order.column())));if(order.direction().equals("desc"))compare=compare.reversed();rows.sort(compare);}
        try(var book=new SXSSFWorkbook(100);var output=new ByteArrayOutputStream()){
            try {
                book.setCompressTempFiles(true);
                var header=book.createCellStyle();header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                var font=book.createFont();font.setBold(true);font.setColor(IndexedColors.WHITE.getIndex());header.setFont(font);header.setWrapText(true);
                var decimal=book.createCellStyle();decimal.setDataFormat(book.createDataFormat().getFormat("#,##0.############"));
                var sheet=book.createSheet("Chi tiết nhóm");
                headings(sheet,header,HEADINGS);
                int[] widths={16,14,10,60,14,14,25,25,25,25,25,25,25};for(int i=0;i<widths.length;i++)sheet.setColumnWidth(i,widths[i]*256);
                var rounds=new HashMap<String,Round>();report.rounds().forEach(r->rounds.put(r.round().id(),r.round()));
                int index=1;for(var row:rows){
                    var line=sheet.createRow(index++);var round=rounds.get(row.roundId());
                    text(line,0,row.semester().academicYear());text(line,1,row.semester().code());number(line,2,""+round.number(),decimal);text(line,3,label(row.group()));
                    String[] keys={"recipients","awards","amount","openingBalance","tuitionPaid","generatedFund","budget","grantedAmount","remaining"};
                    for(int i=0;i<keys.length;i++)number(line,i+4,amount(row,keys[i]),decimal);
                }
                sheet.createFreezePane(4,1);sheet.setAutoFilter(new CellRangeAddress(0,Math.max(0,index-1),0,12));
                var info=book.createSheet("Phạm vi thống kê");headings(info,header,"Nội dung","Giá trị");info.setColumnWidth(0,35*256);info.setColumnWidth(1,100*256);
                var q=report.filters();var groups=report.rounds().stream().flatMap(r->r.round().groups().stream()).toList();
                String[][] facts={
                    {"Năm học",q.academicYear()},
                    {"Học kỳ",q.semesterId()==null?"Tất cả":report.rounds().stream().map(r->r.round().semester()).filter(s->s.id().equals(q.semesterId())).map(s->s.name()==null?s.code():s.name()).findFirst().orElse("Học kỳ #"+q.semesterId())},
                    {"Đợt xét",q.roundId()==null?"Tất cả":Optional.ofNullable(rounds.get(q.roundId())).map(Round::name).orElse("Đợt #"+q.roundId())},
                    {"Khóa",choice(groups,q.cohortId(),Group::cohortId,g->g.cohortCode()==null?"Khóa #"+g.cohortId():g.cohortCode())},
                    {"Khoa",choice(groups,q.facultyId(),Group::facultyId,g->g.facultyName()==null?"Khoa #"+g.facultyId():g.facultyName())},
                    {"Nhóm CTĐT",choice(groups,q.groupId(),Group::id,ThongKeExcel::label)},
                    {"CTĐT",q.programmeId()==null?"Tất cả":groups.stream().flatMap(g->g.programmes().stream()).filter(p->p.id().equals(q.programmeId())).map(p->p.name()!=null?p.name():p.code()!=null?p.code():"CTĐT #"+p.id()).findFirst().orElse("CTĐT #"+q.programmeId())},
                    {"Sắp xếp",order.column()==null?"Thứ tự mặc định của báo cáo":HEADINGS[4+COLUMNS.indexOf(order.column())]+(order.direction().equals("asc")?" tăng dần":" giảm dần")},
                    {"Số dòng chi tiết",""+rows.size()},
                    {"Đơn vị tiền","VND. Giữ nguyên dấu của học phí thực nộp và số dư."},
                    {"Phạm vi quỹ","Quỹ là của toàn nhóm CTĐT, kể cả khi lọc một CTĐT thành viên. Tiền cấp theo bộ lọc được trình bày riêng."},
                    {"Qua nhiều học kỳ","Quỹ tách theo từng kỳ; không cộng lặp số dư chuyển kỳ thành ngân sách cả năm."},
                    {"Kết quả","Kết quả và tiền chính thức lấy từ phiên Hội đồng đã được Phó phòng xác nhận."},
                    {"Độ chính xác","Số vượt quá 15 chữ số có nghĩa được giữ dạng văn bản để Excel không làm tròn."}
                };
                for(int i=0;i<facts.length;i++){var line=info.createRow(i+1);text(line,0,facts[i][0]);text(line,1,facts[i][1]);}
                book.write(output);return output.toByteArray();
            }finally{if(!book.dispose())throw new IOException("Cannot remove temporary workbook data");}
        }
    }
    private static String label(Group group){return (group.cohortCode()==null?"Khóa #"+group.cohortId():group.cohortCode())+" · "+(group.facultyName()==null?"Khoa #"+group.facultyId():group.facultyName())+" · "+(group.name()==null?"Nhóm #"+group.id():group.name());}
    private static String choice(List<Group> groups,String id,Function<Group,String> key,Function<Group,String> value){return id==null?"Tất cả":groups.stream().filter(g->id.equals(key.apply(g))).map(value).findFirst().orElse("#"+id);}
    private static void headings(Sheet sheet,CellStyle style,String... values){var row=sheet.createRow(0);row.setHeightInPoints(32);for(int i=0;i<values.length;i++){text(row,i,values[i]);row.getCell(i).setCellStyle(style);}sheet.createFreezePane(0,1);}
    private static void text(Row row,int index,String value){row.createCell(index,CellType.STRING).setCellValue(value);}
    private static void number(Row row,int index,String value,CellStyle style){var n=new BigDecimal(value);if(n.stripTrailingZeros().precision()>15){text(row,index,value);return;}var cell=row.createCell(index,CellType.NUMERIC);cell.setCellValue(n.doubleValue());cell.setCellStyle(style);}
}
