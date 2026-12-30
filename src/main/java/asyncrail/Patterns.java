// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// Modified through 2026-12-30. Pack-specific compatibility fingerprints and runtime caching; see NOTICE.md.

package asyncrail;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import javax.script.ScriptEngine;
import java.util.*;
import jp.ngt.ngtlib.io.ScriptUtil;

/** No speculative JavaScript evaluation. Only memoize booleans returned by verified pure selectors. */
public final class Patterns {
    static final String PLATFORM="51e2a4628643f3127a0fe1628455bfbd1cc342b0036942faf956df423be52a5a";
    static final String GIRDER="2c33c4b146f5c9d30cffae19a7a0a39feebb9382f651fa6be4e6974c68d56e53";
    private static final Set<String> EMPTY=Set.of(PLATFORM,GIRDER,
        "8773f7e5188ced377df65fd61c6c91f161fc894da53ca9b68d1c40ae3d271874",
        "40414be1bd0b15249c13f8fdc67f5e867686d5a33e324a08ae4c97de75befc7b",
        "b9d27906857560c5b60dee9022cdc361ba6219bfcce42394682c217f24973400",
        "4e17eea7cfdf9077eb9cbf5328a99a642b198b3e594804dee21452a2cc5ad3c4",
        "6a9ffdaf1a651b238eab2d28623e69984c2babd51885293a22791398017cb353",
        "c7540b3f0bdf1b71521109881f789d57a366608106e4f8c5b01de7daf30998a4");
    private record Key(String group,int length,int phase) {}
    private static final class State {
        final String kind;
        final Object empty, selector, helper;
        final Map<Key,Boolean> answers=new HashMap<>();
        Object parts;
        State(String kind,ScriptEngine se){
            this.kind=kind;
            empty=se.get("renderRailDynamic");
            selector=se.get("shouldRenderObject");
            helper=se.get("getNoString");
        }
    }
    private static final Map<ScriptEngine,State> known=new IdentityHashMap<>();
    public static void reset(){known.clear();}
    public static void observe(ScriptEngine se,String source) {
        if(!(Features.patterns || Features.skipEmpty) || se==null || source==null || known.size()>=256) return;
        try {
            String normalized=source.replace("\r\n","\n").strip();
            String key=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(normalized.getBytes(StandardCharsets.UTF_8)));
            if(EMPTY.contains(key)) known.put(se,new State(key,se));
        } catch(NoSuchAlgorithmException | RuntimeException unsupported) {known.remove(se);}
    }
    public static boolean empty(ScriptEngine se){
        if(!Features.skipEmpty)return false;
        State s=known.get(se);
        if(s==null || s.empty==null)return false;
        try{return s.empty.equals(se.get("renderRailDynamic"));}
        catch(RuntimeException unsupported){known.remove(se);return false;}
    }
    static int phase(String kind,int count,int pos){
        if(pos<0 || pos>=count)return -1;
        if(PLATFORM.equals(kind))return pos%10;
        if(!GIRDER.equals(kind))return -1;
        if(pos==0)return 6;
        if(pos==count-1)return 7;
        if(pos==count/2)return 8;
        if((count&1)==0 && pos==count/2-1)return 9;
        return Math.min(pos,count-1-pos)%6;
    }
    public static Object select(ScriptEngine se,String fn,Object[] args) {
        State s=Features.patterns?known.get(se):null;
        Key key=null;
        if(s!=null && args.length==4 && fn.equals("shouldRenderObject") && args[1] instanceof String name
                && args[2] instanceof Double n && args[3] instanceof Double p && n==n.intValue() && p==p.intValue()){
            int phase=phase(s.kind,n.intValue(),p.intValue());
            if(phase>=0 && s.selector!=null)try{
                boolean valid=s.selector.equals(se.get(fn));
                if(PLATFORM.equals(s.kind)){
                    Object parts=se.get("static");
                    if(s.parts==null)s.parts=parts;
                    valid&=parts!=null && parts==s.parts && Objects.equals(s.helper,se.get("getNoString"))
                         && se.get("OBJ_CYCLE") instanceof Number cycle && cycle.doubleValue()==10;
                }
                if(valid) {
                    key=new Key(name,n.intValue(),phase);
                    Boolean answer=s.answers.get(key);
                    if(answer!=null)return answer;
                } else known.remove(se);
            }catch(RuntimeException unsupported){known.remove(se);}
        }
        Object result=ScriptUtil.doScriptIgnoreError(se,fn,args);
        if(key!=null && result instanceof Boolean b && s.answers.size()<512)s.answers.put(key,b);
        return result;
    }
}
