package cz.actioncam;

import java.io.*;
import java.util.*;
import org.json.*;

/** Read-only, bounded DCIM inventory. No image downloads or card writes. */
final class CardFiles {
    private static final String ROOT="/var/www/DCIM";
    private static List<String> list(YiClient client,String path) throws Exception {
        client.command(1283,null,path);
        JSONArray array=client.command(1282,null," -D -S",6000).getJSONArray("listing");
        List<String> result=new ArrayList<>();
        for(int i=0;i<array.length();i++) {
            Iterator<String> keys=array.getJSONObject(i).keys();
            while(keys.hasNext())result.add(keys.next());
        }
        return result;
    }
    static Set<String> snapshot(YiClient client) throws Exception {
        Set<String> files=new HashSet<>();
        List<String> dirs=list(client,ROOT);
        int traversed=0;long deadline=YiClient.now()+8000;
        for(String dir:dirs) {
            if(!dir.matches("[0-9]{3}[A-Za-z0-9_]{1,16}/?"))continue;
            if(YiClient.now()>deadline)throw new IOException("Card inventory time limit reached");
            if(++traversed>32)throw new IOException("Too many DCIM directories for bounded verification");
            String path=ROOT+"/"+dir.replaceAll("/$","");
            for(String file:list(client,path)) {
                if(file.toLowerCase(Locale.ROOT).matches("[^/]+\\.(jpg|jpeg)"))files.add(path+"/"+file);
                if(files.size()>20000)throw new IOException("Too many DCIM files for bounded verification");
            }
        }
        // Leave the listing cursor at DCIM, not inside a media folder.
        client.command(1283,null,ROOT);
        return files;
    }
}
