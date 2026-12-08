package com.example.gabackend.common;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashSet;

public final class OwnerValues {
 private OwnerValues() {}
 public static String parse(JsonNode value,int maxLength){
  var names=new LinkedHashSet<String>();
  if(value==null||(!value.isArray()&&!value.isTextual()))throw new IllegalArgumentException("owner须为姓名数组或字符串");
  if(value.isTextual())names.add(value.asText().trim());
  else for(var item:value){
   if(!item.isTextual()||item.asText().isBlank())throw new IllegalArgumentException("负责人姓名不能为空");
   names.add(item.asText().trim());
  }
  String result=String.join("、",names);
  if(result.length()>maxLength)throw new IllegalArgumentException("负责人内容过长");
  return result;
 }
}
