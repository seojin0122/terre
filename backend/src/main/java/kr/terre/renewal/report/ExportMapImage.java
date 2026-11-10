package kr.terre.renewal.report;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import javax.imageio.ImageIO;

/** Optional local map capture only: no remote URLs, bounded bytes and decoded image dimensions. */
final class ExportMapImage {
    private ExportMapImage(){}
    static String accept(String url){
        if(url==null || url.length()>12_000_000 || !(url.startsWith("data:image/png;base64,") || url.startsWith("data:image/jpeg;base64,"))) return null;
        try {
            byte[] bytes=Base64.getDecoder().decode(url.substring(url.indexOf(',')+1));
            try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
                if(input==null) return null;
                var readers=ImageIO.getImageReaders(input);if(!readers.hasNext()) return null;
                var reader=readers.next();
                try{reader.setInput(input,true,true);int w=reader.getWidth(0),h=reader.getHeight(0);
                    if(w<=0 || h<=0 || (long)w*h>15_000_000L)return null;
                } finally {reader.dispose();}
            }
            return Base64.getEncoder().encodeToString(bytes);
        }catch(java.io.IOException | IllegalArgumentException e){return null;}
    }
}
