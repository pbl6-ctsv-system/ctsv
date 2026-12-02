package pbl6.ctsv.hocbong.kkht.hocphi.nhapfile;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;
import static pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelDtos.*;

/** Per-file bounds, never changes process-wide POI/XML configuration. No extraction to disk. */
final class XlsxFileGuard {
    static final int MAX_BYTES=8*1024*1024;
    private static final int MAX_ENTRY=16*1024*1024,MAX_TOTAL=32*1024*1024;
    private XlsxFileGuard() {}
    static XMLStreamReader xml(InputStream input) throws XMLStreamException {
        var factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        factory.setXMLResolver((a,b,c,d)->{throw new XMLStreamException("External entity forbidden");});
        return factory.createXMLStreamReader(input);
    }
    static void check(byte[] bytes) throws IOException,XMLStreamException {
        var names=new HashSet<String>();int total=0;
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                String name=entry.getName(),lower=name.toLowerCase(Locale.ROOT);
                if(names.size()>=128||!names.add(lower)||name.startsWith("/")||name.contains("\\")
                        ||Arrays.asList(name.split("/")).contains(".."))throw new FileFailure("XLSX_UNSAFE_ARCHIVE");
                if(lower.contains("vbaproject")||lower.contains("embeddings/")||lower.contains("externallinks/"))
                    throw new FileFailure("XLSX_ACTIVE_CONTENT");
                byte[] data=zip.readNBytes(MAX_ENTRY+1);total+=data.length;
                if(data.length>MAX_ENTRY||total>MAX_TOTAL)throw new FileFailure("XLSX_EXPANDED_LIMIT");
                if(lower.endsWith(".xml")||lower.endsWith(".rels"))checkXml(data);
            }
        }
        if(!names.contains("[content_types].xml")||!names.contains("xl/workbook.xml"))throw new FileFailure("INVALID_XLSX");
    }
    private static void checkXml(byte[] bytes) throws XMLStreamException {
        var reader=xml(new ByteArrayInputStream(bytes));int depth=0,elements=0,strings=0,styles=0;
        try {
            while(reader.hasNext()){
                int event=reader.next();
                if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)throw new FileFailure("XLSX_UNSAFE_XML");
                if(event==XMLStreamConstants.START_ELEMENT){
                    if(++elements>400000||"si".equals(reader.getLocalName())&&++strings>60003
                            ||"xf".equals(reader.getLocalName())&&++styles>4096)throw new FileFailure("XLSX_XML_LIMIT");
                    if(++depth>64||reader.getAttributeCount()>64)throw new FileFailure("XLSX_XML_LIMIT");
                    for(int i=0;i<reader.getAttributeCount();i++){
                        String key=reader.getAttributeLocalName(i),value=reader.getAttributeValue(i);
                        if(value.length()>4096)throw new FileFailure("XLSX_XML_LIMIT");
                        if("TargetMode".equals(key)&&"External".equalsIgnoreCase(value))throw new FileFailure("XLSX_EXTERNAL_REFERENCE");
                        if("ContentType".equals(key)&&value.toLowerCase(Locale.ROOT).contains("macroenabled"))throw new FileFailure("XLSX_ACTIVE_CONTENT");
                        if(("count".equals(key)||"uniqueCount".equals(key))&&value.matches("[0-9]+")
                                &&(value.length()>6||Long.parseLong(value)>200000))throw new FileFailure("XLSX_XML_LIMIT");
                    }
                } else if(event==XMLStreamConstants.END_ELEMENT)depth--;
                else if(event==XMLStreamConstants.CHARACTERS&&reader.getTextLength()>4096)throw new FileFailure("XLSX_TEXT_LIMIT");
            }
        }finally{reader.close();}
    }
}
