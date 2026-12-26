import type {AuthClient} from '../../types/api';

export type PdfGeometry={page:number;x:number;y:number;width:number;height:number};
export type PdfReadingView = { fit: 'page' | 'width' | 'auto'; zoom: number };
export type PdfViewerProps={
 client:AuthClient;
 fileId:string;
 title:string;
 fileName?:string;
 selectable?:boolean;
 selection?:PdfGeometry|null;
 onSelectionChange?:(value:PdfGeometry|null)=>void;
 initialPage?:number;
 maxSelectionPage?:number;
 onPageChange?:(page:number)=>void;
 expectedSha256?:string;
 onReady?:()=>void;
 continuous?:boolean;
 showDownload?:boolean;
 /** Controlled layout for continuous, bounded document previews. */
 reading?: {
   view: PdfReadingView;
   change: (view: PdfReadingView) => void;
   initialScroll?: number;
   onScroll?: (top: number) => void;
   tools?: import('react').ReactNode;
 };
 compact?:boolean;
 /** Fill a parent with a bounded height; only the page area scrolls. */
 fillContainer?:boolean;
};
