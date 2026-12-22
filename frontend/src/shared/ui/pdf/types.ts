import type {AuthClient} from '../../types/api';

export type PdfGeometry={page:number;x:number;y:number;width:number;height:number};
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
 compact?:boolean;
 /** Fill a parent with a bounded height; only the page area scrolls. */
 fillContainer?:boolean;
};
