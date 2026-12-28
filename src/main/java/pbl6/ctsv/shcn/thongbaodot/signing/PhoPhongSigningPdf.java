package pbl6.ctsv.shcn.thongbaodot.signing;

import org.apache.pdfbox.Loader;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;

/** PP-03 requires the box to fit both the visible crop and the physical MediaBox. */
final class PhoPhongSigningPdf {
    private PhoPhongSigningPdf() {
    }

    static CaPdfPreflight.Input inspect(byte[] bytes, CaPdfPreflight.Box box) {
        var input = CaPdfPreflight.inspect(bytes, box);
        try (var pdf = Loader.loadPDF(bytes)) {
            var page = pdf.getPage(box.page() - 1).getMediaBox();
            if (box.x() < page.getLowerLeftX() || box.y() < page.getLowerLeftY()
                    || box.x() + box.width() > page.getUpperRightX()
                    || box.y() + box.height() > page.getUpperRightY())
                throw new CaFailure("PDF_GEOMETRY_INVALID");
            return input;
        } catch (java.io.IOException e) {
            throw new CaFailure("PDF_INVALID");
        }
    }
}
