import { PdfViewer, type PdfViewerProps } from '../../../shared/ui/pdf';

export function DossierPdf(props: PdfViewerProps) {
  return <PdfViewer {...props} compact continuous fillContainer />;
}
