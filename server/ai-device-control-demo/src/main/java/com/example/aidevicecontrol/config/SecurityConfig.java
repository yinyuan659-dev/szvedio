package com.example.aidevicecontrol.config;

import com.example.aidevicecontrol.filter.AccessLogFilter;
import com.example.aidevicecontrol.filter.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;
    
    @Autowired
    private AccessLogFilter accessLogFilter;

    @Autowired
    private com.example.aidevicecontrol.security.AgentAdminAccess agentAdminAccess;



    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }


    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource())) // 添加CORS支持
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(accessLogFilter, UsernamePasswordAuthenticationFilter.class)  // 访问日志记录（最先执行）
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)  // JWT认证
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.DELETE, "/api/thin-config/**").hasAuthority("ADMIN") // 客户端都不调，原来免登录可清任意设备配置
                        .requestMatchers("/api/thin-config/**").permitAll()           // GET / PUT 的 token 和归属在 Controller 按 acl_mode_thin_get / thin_put 记录或拦截
                        .requestMatchers("/api/thin-config/clearConfig/**").permitAll()
                        .requestMatchers("/api/auth/login").permitAll()           // 设备端登录
                        .requestMatchers("/api/auth/login/device").permitAll()    // iOS一机一码登录
                        .requestMatchers("/api/auth/login/simple").permitAll()    // 简单登录
                        .requestMatchers("/api/auth/login/control").permitAll()   // 控制端登录
                        .requestMatchers("/api/auth/register").permitAll()
                        .requestMatchers("/api/auth/register/device").permitAll()   // 设备端注册
                        .requestMatchers("/api/auth/register/control").permitAll()  // 控制端注册
                        .requestMatchers("/api/auth/reset-secondary-password").permitAll()  // 重置二级密码
                        .requestMatchers("/api/auth/latest-download").permitAll() // 最新版下载地址（登录页公开获取，无需登录）
                        .requestMatchers("/api/auth/level-names").permitAll()     // 会员等级名（第 5 级总后台可改），后台/PC 显示用
                        .requestMatchers("/api/auth/check-username").permitAll()  // 检查用户名
                        .requestMatchers("/api/auth/check-device").permitAll()    // 检查设备号是否有账号
                        .requestMatchers("/api/auth/hw-challenge").permitAll()    // §76 硬件密钥一次性挑战值（登录前领）
                        .requestMatchers("/api/auth/captcha").permitAll()         // PC 登录图形验证码（登录前领，按 IP 限频）
                        .requestMatchers("/api/auth/pc-device-kick").permitAll()  // PC 登录超上限：凭 1009 的凭证移除一台电脑（开了二级密码的还要二级密码）
                        .requestMatchers("/api/auth/exists/**").permitAll()       // zjc_worker查询账号是否存在
                        .requestMatchers("/api/auth/register/device/simple").permitAll()  // iOS简化注册
                        .requestMatchers("/api/auth/register/android").permitAll()         // Android注册
                        .requestMatchers("/api/auth/login/android").permitAll()            // Android登录
                        // 注意：/api/auth/stream/token 需要JWT验证，不放行！
                        .requestMatchers("/api/admin/login").permitAll()          // 管理后台登录
                        .requestMatchers("/api/admin/**").access(agentAdminAccess) // 总后台接口：管理员；子代理只放行总后台开通给它的那几页接口（AgentAdminAccess）
                        .requestMatchers("/api/agent/login").permitAll()          // 代理后台登录
                        .requestMatchers("/api/agent/sub/login").permitAll()      // 子帐户登录（iOS 管理端）
                        .requestMatchers("/api/agent/app-login").permitAll()      // iOS 管理端统一登录（二级代理 / 子帐户都走这里）
                        .requestMatchers("/api/agent/**").hasAuthority("AGENT")   // 代理后台接口只认代理 token
                        .requestMatchers("/api/activation/device/**").permitAll() // 设备状态查询
                        .requestMatchers(HttpMethod.GET, "/api/activation/trial/config").permitAll() // 试用配置（只读）
                        .requestMatchers("/api/binding/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/config/all").hasAuthority("ADMIN")  // 全量系统配置仅总后台
                        .requestMatchers(HttpMethod.GET, "/api/config/**").permitAll()             // 客户端只读公开配置
                        .requestMatchers("/api/config/**").access(agentAdminAccess)                // 改配置：总后台；子代理有「运营配置」权限可改广告 / App 更新 / 快门
                        .requestMatchers(HttpMethod.GET, "/api/membership/**").permitAll()
                        .requestMatchers("/api/membership/**").hasAuthority("ADMIN")               // 开通会员/调试用仅总后台
                        .requestMatchers("/ws/**").permitAll()
                        .requestMatchers("/app/**").permitAll()
                        .requestMatchers("/topic/**").permitAll()
                        .requestMatchers("/api/test/**").hasAuthority("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/screenshot/upload", "/api/screenshot/clipboard/upload").permitAll()  // 设备上报
                        .requestMatchers("/api/screenshot/**").hasAuthority("ADMIN")               // 查看/删除/开关仅总后台
                        .requestMatchers("/api/chain/**").permitAll()              // Chain图片上传
                        .requestMatchers("/api/srs/**").permitAll()                 // SRS服务器回调（IP白名单在Controller层验证）
                        .requestMatchers("/api/mediamtx/**").permitAll()            // §134 MediaMTX 鉴权/生命周期回调（IP白名单在Controller层验证）
                        .requestMatchers("/internal/ws/**").permitAll()             // 部署排空，Controller 只认宿主机直连容器端口
                        .requestMatchers("/api/nodeagent/**").permitAll()           // 服务器同步脚本（SSH 防爆破），Controller 校验 X-Node-Token
                        .requestMatchers("/api/p2plog/**").permitAll()              // P2P诊断日志上报（各端设备，开关关闭时服务端直接丢弃）
                        .requestMatchers("/api/otglog/**").permitAll()              // 外接OTG摄像头诊断日志上报（Android设备，与p2plog同构）
                        .requestMatchers(HttpMethod.POST, "/api/netdiag/upload").permitAll() // PC 网络诊断报告（netdiag.exe，往往正是登录不上才跑）
                        .requestMatchers("/api/srtlog/**").permitAll()              // §143 SRT直推诊断日志上报（Android 推流端 + PC 拉流端，开关关闭时直接丢弃）
                        .requestMatchers("/api/loginrecord/**").permitAll()         // §114 Android登录记录上报（登录页手动上传，排查设备id变化，无开关）
                        .requestMatchers("/api/zjc/**").permitAll()                 // zjc_worker 下发查询/安装状态上报（PC设备，无需登录）
                        .requestMatchers("/api/logfile/**").permitAll()             // §93 日志文件手动上传（客户浏览器直传，免登录）
                        .requestMatchers("/logupload.html").permitAll()             // §93 客户日志上传页（静态页，免登录）
                        .requestMatchers("/native-ws/**", "/ws/**", "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/**").hasAuthority("ADMIN")     // metrics 等原来对公网开着
                        .anyRequest().authenticated()
                );

        return http.build();
    }


    /*
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().permitAll()  // 临时放行所有请求，用于测试
                );

        return http.build();
    }*/



    // 添加CORS配置，支持iOS应用跨域请求
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.addAllowedOriginPattern("*"); // 允许所有来源
        configuration.addAllowedMethod("*"); // 允许所有HTTP方法
        configuration.addAllowedHeader("*"); // 允许所有请求头
        configuration.setAllowCredentials(true); // 允许携带凭证

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}