package com.baba.security;
import com.baba.exception.BusinessRuleException;
public final class PasswordPolicy {
 public static final String PATTERN="^(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{8}$";
 public static final String MESSAGE="كلمة المرور يجب أن تكون 8 خانات بالضبط، حروف إنجليزية وأرقام وتحتوي الاثنين.";
 private PasswordPolicy(){}
 public static void validate(String value){if(value==null||!value.matches(PATTERN))throw new BusinessRuleException(MESSAGE);}
}
