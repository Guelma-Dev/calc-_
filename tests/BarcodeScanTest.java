package dz.guelma.hanout;
import java.util.*;
/** Canonicalization, scan-resolution order, duplicate-merge keeper,
 *  register->reload->scan-twice simulation, update parsing. */
public class BarcodeScanTest {
    static int passed=0, failed=0;
    static void ok(String n, boolean c){ if(c)passed++; else{failed++;System.out.println("FAIL "+n);} }
    static void eqs(String n,String g,String w){ if(w.equals(g))passed++; else{failed++;System.out.println("FAIL "+n+": got ["+g+"] want ["+w+"]");} }
    public static void main(String[] a){
        // canonicalization
        eqs("ean13 same", Barcodes.canonical("6130433000200"), "6130433000200");
        eqs("gtin14->ean13", Barcodes.canonical("06130433000200"), "6130433000200");
        eqs("upc12->ean13", Barcodes.canonical("012345678905"), "0012345678905");
        eqs("spaces/hyphens", Barcodes.canonical("6130 433-000200"), "6130433000200");
        eqs("arabic-indic digits", Barcodes.canonical("٦١٣٠٤٣٣٠٠٠٢٠٠"), "6130433000200");
        eqs("eastern digits", Barcodes.canonical("۶۱۳۰۴۳۳۰۰۰۲۰۰"), "6130433000200");
        eqs("fullwidth", Barcodes.canonical("６１３０４３３０００２００"), "6130433000200");
        eqs("ean8 stays", Barcodes.canonical("96385074"), "96385074");
        eqs("empty", Barcodes.canonical("  "), "");
        eqs("null", Barcodes.canonical(null), "");
        // UPC-E: 01234565 -> UPC-A 012345000065 (check digit valid) -> EAN-13
        eqs("upc-e expand", Barcodes.expandUpcE("01234565"), "012345000065");
        eqs("upc-e canonical", Barcodes.canonical("01234565"), "0012345000065");
        ok("upc-e bad check not expanded", Barcodes.expandUpcE("01234560")==null);
        ok("ean8 not upc-e (ns=9)", Barcodes.expandUpcE("96385074")==null);
        ok("sameCode gtin14/ean13", Barcodes.sameCode("06130433000200","6130433000200"));
        ok("sameCode upc/ean", Barcodes.sameCode("012345678905","0012345678905"));
        ok("variants legacy", Barcodes.variants("6130433000200").contains("06130433000200"));
        // scan resolution order: shop > catalog > cache > unknown
        ok("shop wins", ScanLogic.resolve(true,true,true)==ScanLogic.SHOP);
        ok("catalog second", ScanLogic.resolve(false,true,true)==ScanLogic.CATALOG);
        ok("cache third", ScanLogic.resolve(false,false,true)==ScanLogic.CACHE);
        ok("unknown last", ScanLogic.resolve(false,false,false)==ScanLogic.UNKNOWN);
        ok("neg ttl 3d fresh", ScanLogic.negativeCacheFresh(1000,1000+2L*86400000));
        ok("neg ttl 3d stale", !ScanLogic.negativeCacheFresh(1000,1000+4L*86400000));
        ok("unknown needs 2 frames", !ScanLogic.unknownConfirmed("613","613",1,false)
            && ScanLogic.unknownConfirmed("613","613",2,false)
            && !ScanLogic.unknownConfirmed("613","999",2,false)
            && ScanLogic.unknownConfirmed(null,"613",1,true));
        // duplicate merge keeper: priced row wins, stock summed by caller
        ok("keeper priced", ScanLogic.keeperIndex(new long[]{1,2},new long[]{0,130},new long[]{24,0})==1);
        ok("keeper stocked", ScanLogic.keeperIndex(new long[]{1,2},new long[]{130,130},new long[]{0,5})==1);
        ok("keeper oldest", ScanLogic.keeperIndex(new long[]{5,2},new long[]{130,130},new long[]{5,5})==1);
        // register -> "reload DB" (new map from persisted canonical rows) -> scan twice
        Map<String,String> persisted=new HashMap<String,String>();
        persisted.put(Barcodes.canonical("06130433000200"),"حليب"); // saved as GTIN-14
        for(int i=0;i<2;i++){
            String hit=null;
            for(String v: Barcodes.variants("6130433000200")) if(persisted.containsKey(v)){hit=persisted.get(v);break;}
            eqs("reload scan hit "+i, String.valueOf(hit), "حليب");
        }
        // catalog-hit path logic with real parse (photo included)
        List<Catalog.Entry> es=Catalog.parseCatalogJson("{\"products\":[{\"barcode\":\"06130433000200\",\"name\":\"Lait\",\"image_url\":\"https://images.openfoodfacts.org/x.jpg\"}]}");
        ok("catalog photo parsed", es.size()==1 && es.get(0).photo.endsWith("x.jpg"));
        eqs("catalog barcode canonical", es.get(0).barcode, "6130433000200");
        Catalog.install(es);
        ok("catalog lookup ean13", Catalog.lookup("6130433000200")!=null);
        ok("catalog lookup gtin14", Catalog.lookup("06130433000200")!=null);
        // update parsing
        UpdateCheck.Info u=UpdateCheck.parse("{\"versionCode\":5,\"versionName\":\"1.4\",\"apkUrl\":\"https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/comptoir.apk\",\"notes\":[\"a\",\"b\"],\"mandatory\":true,\"size\":123,\"sha256\":\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\"}",4);
        ok("update newer", u!=null && u.versionCode==5 && u.mandatory && u.notes.equals("a\nb"));
        ok("update not newer", UpdateCheck.parse("{\"versionCode\":4,\"apkUrl\":\"https://x/y.apk\"}",4)==null);
        ok("update http rejected", UpdateCheck.parse("{\"versionCode\":5,\"apkUrl\":\"http://x/y.apk\"}",4)==null);
        ok("update garbage", UpdateCheck.parse("nope",4)==null);
        ok("update bad sha", UpdateCheck.parse("{\"versionCode\":5,\"apkUrl\":\"https://x/y.apk\",\"sha256\":\"zz\"}",4)==null);
        System.out.println("BarcodeScanTest: "+passed+" passed, "+failed+" failed");
        if(failed>0)System.exit(1);
    }
}
