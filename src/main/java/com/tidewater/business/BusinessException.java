package com.tidewater.business;
public class BusinessException extends RuntimeException {
 public final int status;
 public BusinessException(int status,String code){super(code);this.status=status;}
}
