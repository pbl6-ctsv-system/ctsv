package pbl6.ctsv.hocbong.kkht.hocphi.nhapfile;

import java.io.*;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;
import javax.xml.stream.*;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.SharedStrings;
import org.apache.poi.xssf.model.StylesTable;
import static pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelDtos.*;

/** Bounded streaming XLSX import, independent of DB/auth/HTTP and source mapping. */
public final class HocPhiExcelParser {
    public static final String PROFILE="hoc-phi-xlsx-v1";
    private static final String[] HEADERS={"MaSinhVien","MaHocKy","HocPhiDaNop"};
    private record Cell(String raw,String type,boolean formula,boolean date) {}
    public KetQua doc(byte[] input){
        if(input==null||input.length==0)throw new FileFailure("INVALID_XLSX");
        if(input.length>XlsxFileGuard.MAX_BYTES)throw new FileFailure("XLSX_FILE_LIMIT");
        byte[] bytes=input.clone();
        try {
            XlsxFileGuard.check(bytes);
            try(var pkg=OPCPackage.open(new ByteArrayInputStream(bytes))){
                var source=new XSSFReader(pkg);source.setUseReadOnlySharedStringsTable(true);
                var sheets=(XSSFReader.SheetIterator)source.getSheetsData();
                if(!sheets.hasNext())throw new FileFailure("XLSX_SHEET_INVALID");
                List<Dong> rows;
                try(var sheet=sheets.next()){
                    if(!"Sheet1".equals(sheets.getSheetName()))throw new FileFailure("XLSX_SHEET_INVALID");
                    rows=read(sheet,source.getSharedStringsTable(),source.getStylesTable());
                }
                if(sheets.hasNext())throw new FileFailure("XLSX_SHEET_INVALID");
                if(rows.isEmpty())throw new FileFailure("XLSX_NO_DATA");
                return new KetQua("Sheet1",PROFILE,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),rows);
            }
        }catch(FileFailure e){throw e;}
        catch(RuntimeException e){
            if(e instanceof NumberFormatException||e instanceof org.apache.poi.ooxml.POIXMLException
                    ||e instanceof org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException)
                throw new FileFailure("INVALID_XLSX",e);
            throw e;
        }catch(Exception e){throw new FileFailure("INVALID_XLSX",e);}
    }
    private List<Dong> read(InputStream input,SharedStrings strings,StylesTable styles) throws XMLStreamException {
        var reader=XlsxFileGuard.xml(input);var rows=new ArrayList<Dong>();
        Map<Integer,Cell> cells=new HashMap<>();int row=0,lastRow=0;boolean header=false;
        try {
            while(reader.hasNext()){
                int event=reader.next();
                if(event==XMLStreamConstants.START_ELEMENT&&"worksheet".equals(reader.getLocalName())
                        &&!"http://schemas.openxmlformats.org/spreadsheetml/2006/main".equals(reader.getNamespaceURI()))throw new FileFailure("XLSX_SHEET_INVALID");
                if(event==XMLStreamConstants.START_ELEMENT&&"row".equals(reader.getLocalName())){
                    String position=reader.getAttributeValue(null,"r");row=position==null?lastRow+1:Integer.parseInt(position);
                    if(row<=lastRow||row>20001)throw new FileFailure("XLSX_ROW_LIMIT");cells=new HashMap<>();
                } else if(event==XMLStreamConstants.START_ELEMENT&&"c".equals(reader.getLocalName())){
                    String reference=reader.getAttributeValue(null,"r");
                    if(reference==null)throw new FileFailure("XLSX_CELL_INVALID");
                    var ref=new CellReference(reference);int column=ref.getCol();
                    if(ref.getRow()!=row-1||column<0||column>2||cells.containsKey(column))throw new FileFailure("XLSX_COLUMN_INVALID");
                    cells.put(column,cell(reader,strings,styles));
                } else if(event==XMLStreamConstants.END_ELEMENT&&"row".equals(reader.getLocalName())){
                    lastRow=row;
                    if(row==1){
                        for(int i=0;i<3;i++)if(cells.get(i)==null||cells.get(i).formula()||!HEADERS[i].equals(cells.get(i).raw()))throw new FileFailure("XLSX_HEADER_INVALID");
                        header=true;
                    }else if(cells.values().stream().anyMatch(c->c.raw()!=null&&!c.raw().isBlank()||c.formula())){
                        if(!header)throw new FileFailure("XLSX_HEADER_INVALID");rows.add(row(row,cells));
                    }
                }
            }
        }finally{reader.close();}
        if(!header)throw new FileFailure("XLSX_HEADER_INVALID");return rows;
    }
    private Cell cell(XMLStreamReader reader,SharedStrings strings,StylesTable styles) throws XMLStreamException {
        String type=reader.getAttributeValue(null,"t"),style=reader.getAttributeValue(null,"s");
        boolean date=false,formula=false;
        if(style!=null){
            int index=Integer.parseInt(style);
            if(styles==null||index<0||index>=styles.getNumCellStyles())throw new FileFailure("XLSX_CELL_INVALID");
            var value=styles.getStyleAt(index);date=DateUtil.isADateFormat(value.getDataFormat(),value.getDataFormatString());
        }
        var text=new StringBuilder();String raw=null;
        while(reader.hasNext()){
            int event=reader.next();String name=event==XMLStreamConstants.START_ELEMENT||event==XMLStreamConstants.END_ELEMENT?reader.getLocalName():"";
            if(event==XMLStreamConstants.START_ELEMENT&&"f".equals(name))formula=true;
            if(event==XMLStreamConstants.START_ELEMENT&&("v".equals(name)||"t".equals(name))){
                String value=reader.getElementText();if(value.length()>128)throw new FileFailure("XLSX_TEXT_LIMIT");text.append(value);
                if(text.length()>128)throw new FileFailure("XLSX_TEXT_LIMIT");
            }
            if(event==XMLStreamConstants.END_ELEMENT&&"c".equals(name))break;
        }
        if(!text.isEmpty())raw=text.toString();
        if("s".equals(type)&&raw!=null){
            int index=Integer.parseInt(raw);
            if(strings==null||index<0||index>=strings.getUniqueCount())throw new FileFailure("XLSX_CELL_INVALID");
            try{raw=strings.getItemAt(index).getString();}
            catch(IllegalStateException|IndexOutOfBoundsException e){throw new FileFailure("XLSX_CELL_INVALID",e);}
            if(raw.length()>128)throw new FileFailure("XLSX_TEXT_LIMIT");
        }
        return new Cell(raw,type,formula,date);
    }
    private Dong row(int index,Map<Integer,Cell> cells){
        var errors=new ArrayList<Loi>();String student=identifier(cells.get(0),"MaSinhVien",false,errors);
        String term=identifier(cells.get(1),"MaHocKy",true,errors);BigDecimal paid=money(cells.get(2),errors);
        return new Dong(index,raw(cells.get(0)),raw(cells.get(1)),raw(cells.get(2)),student,term,paid,errors);
    }
    private String identifier(Cell cell,String column,boolean semester,List<Loi> errors){
        if(cell==null)cell=new Cell(null,null,false,false);
        if(!usable(cell,column,errors))return null;
        String value=cell.raw();
        if(value==null||value.isBlank()){errors.add(new Loi(column,"THIEU_MA"));return null;}
        if(cell.type()==null||"n".equals(cell.type()))try {
            var number=new BigDecimal(value).stripTrailingZeros();
            if((long)number.precision()-number.scale()>15){errors.add(new Loi(column,"MA_SO_KHONG_CHINH_XAC"));return null;}
            if(number.scale()>0||number.signum()<0)throw new NumberFormatException();
            value=number.toPlainString();
        }catch(RuntimeException e){errors.add(new Loi(column,"MA_KHONG_HOP_LE"));return null;}
        if(semester){
            if(!value.matches("[0-9]{3,4}")){errors.add(new Loi(column,"MA_HOC_KY_KHONG_HOP_LE"));return null;}
            return value.length()==3?value+"0":value;
        }
        if(!value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")){errors.add(new Loi(column,"MA_KHONG_HOP_LE"));return null;}
        return value;
    }
    private BigDecimal money(Cell cell,List<Loi> errors){
        if(cell==null)cell=new Cell(null,null,false,false);
        String column="HocPhiDaNop";if(!usable(cell,column,errors))return null;
        String value=cell.raw();
        if(value==null||value.isBlank()){errors.add(new Loi(column,"THIEU_HOC_PHI"));return null;}
        if("-".equals(value.strip()))return BigDecimal.ZERO;
        try {
            if(cell.type()!=null&&!"n".equals(cell.type())&&!value.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?"))throw new NumberFormatException();
            var number=new BigDecimal(value).stripTrailingZeros();
            if(number.signum()<0||(long)number.precision()-number.scale()>18||number.scale()>10)throw new NumberFormatException();
            return number;
        }catch(NumberFormatException|ArithmeticException e){errors.add(new Loi(column,"HOC_PHI_KHONG_HOP_LE"));return null;}
    }
    private boolean usable(Cell cell,String column,List<Loi> errors){
        if(cell==null)return true;
        String error=cell.formula()?"KHONG_NHAN_CONG_THUC":cell.date()?"KHONG_NHAN_NGAY":
            cell.type()!=null&&!Set.of("s","n","inlineStr","str").contains(cell.type())?"KIEU_O_KHONG_HOP_LE":null;
        if(error!=null){errors.add(new Loi(column,error));return false;}return true;
    }
    private static String raw(Cell cell){return cell==null?null:cell.raw();}
}
