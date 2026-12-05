package com.example.aidevicecontrol;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

public class PassWorldTest {

    public static void main(String[] args) {
      PasswordEncoder passwordEncoder=new BCryptPasswordEncoder();
      System.out.println(passwordEncoder.encode("123456"));
    }
}
