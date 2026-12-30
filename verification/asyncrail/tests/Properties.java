// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package qa;
import java.util.*;
import org.spongepowered.asm.service.*;
public class Properties implements IGlobalPropertyService{
 private record Key(String name)implements IPropertyKey{}
 private final Map<IPropertyKey,Object> props=new HashMap<>();
 public IPropertyKey resolveKey(String name){return new Key(name);}
 public <T>T getProperty(IPropertyKey k){return (T)props.get(k);}
 public void setProperty(IPropertyKey k,Object v){props.put(k,v);}
 public <T>T getProperty(IPropertyKey k,T d){return (T)props.getOrDefault(k,d);}
 public String getPropertyString(IPropertyKey k,String d){return getProperty(k,d);}
}
