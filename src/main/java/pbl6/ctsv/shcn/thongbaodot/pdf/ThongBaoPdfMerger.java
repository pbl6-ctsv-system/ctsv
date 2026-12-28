package pbl6.ctsv.shcn.thongbaodot.pdf;

import java.io.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

public class ThongBaoPdfMerger {
    public record Merged(byte[] bytes, int noticePages, int totalPages) {
        public Merged {
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    public static void outsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("PDF/Excel I/O must run outside SQL transaction");
    }

    public int inspect(byte[] bytes) {
        outsideTransaction();
        if (bytes != null && bytes.length > CaPdfPreflight.MAX_BYTES)
            throw new ThongBaoDotFailure(413, "SHCN_PDF_VUOT_DUNG_LUONG");
        if (bytes == null || bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D'
                || bytes[3] != 'F' || bytes[4] != '-')
            throw new ThongBaoDotFailure(400, "PDF_INVALID");
        try (var d = Loader.loadPDF(bytes)) {
            if (d.isEncrypted())
                throw new ThongBaoDotFailure(400, "PDF_ENCRYPTED");
            if (d.getNumberOfPages() < 1)
                throw new ThongBaoDotFailure(400, "PDF_INVALID");
            var crop = d.getPage(0).getCropBox();
            CaPdfPreflight.inspect(bytes, new CaPdfPreflight.Box(1, crop.getLowerLeftX(), crop.getLowerLeftY(),
                    crop.getWidth(), crop.getHeight()));
            return d.getNumberOfPages();
        } catch (InvalidPasswordException e) {
            throw new ThongBaoDotFailure(400, "PDF_ENCRYPTED");
        } catch (IOException | CaFailure | IllegalArgumentException e) {
            throw new ThongBaoDotFailure(400, "PDF_INVALID");
        }
    }

    public Merged merge(byte[] notice, byte[] appendix) {
        outsideTransaction();
        int first = inspect(notice), last = inspect(appendix);
        try (var a = Loader.loadPDF(notice); var b = Loader.loadPDF(appendix); var out = new PDOutput()) {
            var merger = new PDFMergerUtility();
            merger.appendDocument(out.doc, a);
            merger.appendDocument(out.doc, b);
            out.doc.save(out.bytes);
            byte[] result = out.bytes.toByteArray();
            int total = inspect(result);
            if (total != first + last)
                throw new IllegalStateException("Unexpected merged PDF page count");
            return new Merged(result, first, total);
        } catch (IOException e) {
            throw new ThongBaoDotFailure(400, "PDF_INVALID");
        }
    }

    private static final class PDOutput implements AutoCloseable {
        final org.apache.pdfbox.pdmodel.PDDocument doc = new org.apache.pdfbox.pdmodel.PDDocument(
                IOUtils.createMemoryOnlyStreamCache());
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        public void close() throws IOException {
            doc.close();
            bytes.close();
        }
    }
}
