package kr.terre.global.security.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;
import javax.crypto.spec.SecretKeySpec;
import kr.terre.TerreProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 보안 설정. 로그인 토큰(JWT)은 HttpOnly 쿠키로 받고, 서버는 세션을 만들지 않아요.
 * 토큰을 만드는 쪽(발급)은 따로 두고, 여기서는 들어온 토큰을 읽고 검증하는 규칙만 정해요.
 */
@Configuration
public class SecurityConfig {

    /** 로그인 토큰을 담는 쿠키 이름 (프론트와 약속된 값) */
    public static final String TOKEN_COOKIE = "terre_token";
    /** 리프레시 토큰을 담는 쿠키 이름. */
    public static final String REFRESH_COOKIE = "terre_refresh";
    /**
     * 가입·로그인 경로. 로그인 전에 호출하는 공개 경로라서 브라우저에 남은 접속 쿠키(폐기·만료·소유 회원 정지·삭제 등)와
     * 상관없이 처리돼야 한다(새 계정 가입 · 계정 전환 포함). 그래서 이 경로에서는 접속 토큰 쿠키를 아예 읽지 않는다.
     */
    private static final Set<String> ANONYMOUS_PATHS = Set.of("/api/v1/auth/signup", "/api/v1/auth/login");
    /**
     * 로그아웃·재발급 경로. 접속 토큰을 쓸 수 없으면(해석 실패, 또는 소유 회원이 정지·삭제돼 인증 변환기가 거절) 401 을 내지 않고
     * 토큰이 없는 것으로 다룬다. 그래야 정지된 회원도 로그아웃으로 쿠키를 지울 수 있다.
     */
    private static final Set<String> TOKEN_OPTIONAL_PATHS = Set.of("/api/v1/auth/logout", "/api/v1/auth/refresh");
    private static final Pattern VECTOR_TILE_PATH = Pattern.compile("/api/v1/tiles/[^/]+/[^/]+/[^/]+/[^/]+\\.mvt");
    private static final Pattern DEM_TILE_PATH = Pattern.compile("/api/v1/tiles/dem/[^/]+/[^/]+/[^/]+\\.png");

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, BearerTokenResolver cookieTokenResolver,
            Converter<Jwt, AbstractAuthenticationToken> memberJwtConverter) throws Exception {
        http
                // 토큰 방식 CSRF 는 끈다. 대신 쿠키는 SameSite=Lax 이고 JSON 요청만 받아요.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 가입·로그인·로그아웃·재발급은 로그인 없이 호출할 수 있다(가입은 로그인 전에 하는 일이다).
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/signup", "/api/v1/auth/login",
                                "/api/v1/auth/logout", "/api/v1/auth/refresh").permitAll()
                        .requestMatchers(SecurityConfig::isPublicMapGet).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // 오류 응답을 그리는 내부 경로(/error)는 로그인 없이 열어 둔다. 막으면 오류가 401 로 덮여 버린다.
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/renewal/meta").permitAll()
                        // OCR worker endpoints enforce their own non-empty X-OCR-Worker-Token.
                        .requestMatchers("/api/v1/renewal/internal/ocr/**").permitAll()
                        .requestMatchers("/api/v1/admin/**", "/api/v1/renewal/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(cookieTokenResolver)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(memberJwtConverter)));
        return http.build();
    }

    /**
     * Authorization 헤더 대신 terre_token 쿠키에서 토큰을 꺼내요. 쿠키가 없으면 로그인 전으로 봐요.
     * 로그아웃·재발급 요청만 예외예요: 만료·폐기된 접속 토큰을 들고 와도 401 이 아니라 정상 처리돼야 해서,
     * 토큰이 유효하지 않으면 쿠키가 없는 것처럼(null) 다뤄요.
     */
    @Bean
    BearerTokenResolver cookieTokenResolver(JwtDecoder activeJwtDecoder,
            Converter<Jwt, AbstractAuthenticationToken> memberJwtConverter) {
        return request -> {
            // 공개 기준 지도는 MapLibre가 직접 요청하므로 만료·폐기 쿠키에 영향을 받지 않는다.
            if (isPublicMapGet(request) || "/api/v1/renewal/meta".equals(request.getRequestURI())
                    || request.getRequestURI().startsWith("/api/v1/renewal/internal/ocr/")) {
                return null;
            }
            // 1) 쿠키 목록을 꺼낸다. 쿠키가 하나도 없으면 null 이다.
            Cookie[] cookies = request.getCookies();
            if (cookies == null) {
                return null;
            }
            for (Cookie cookie : cookies) {
                if (TOKEN_COOKIE.equals(cookie.getName())) {
                    String token = cookie.getValue();
                    String uri = request.getRequestURI();
                    // 2) 가입·로그인 경로이면 쿠키 상태와 상관없이 토큰이 없는 것으로 다룬다(공개 경로가 옛 쿠키 때문에 401 이 되지 않게).
                    if (ANONYMOUS_PATHS.contains(uri)) {
                        return null;
                    }
                    // 3) 로그아웃·재발급 경로이면 토큰을 쓸 수 있는지 먼저 확인한다. 쓸 수 없으면(만료·폐기·회원 정지·삭제) null 로 로그인 전 취급해 401 을 막는다.
                    if (TOKEN_OPTIONAL_PATHS.contains(uri) && !isUsable(activeJwtDecoder, memberJwtConverter, token)) {
                        return null;
                    }
                    // 4) 그 밖의 경로, 또는 쓸 수 있는 토큰은 그대로 돌려준다.
                    return token;
                }
            }
            return null;
        };
    }

    private static boolean isPublicMapGet(HttpServletRequest request) {
        return HttpMethod.GET.matches(request.getMethod())
                && ("/api/v1/layers".equals(request.getRequestURI())
                || "/api/v1/renewal/layers".equals(request.getRequestURI())
                || VECTOR_TILE_PATH.matcher(request.getRequestURI().replace("/api/v1/renewal/tiles/", "/api/v1/tiles/")).matches()
                || DEM_TILE_PATH.matcher(request.getRequestURI().replace("/api/v1/renewal/tiles/", "/api/v1/tiles/")).matches());
    }

    /**
     * 토큰을 쓸 수 있는지 확인한다. 디코더(서명·만료·허용 목록 검증 포함)로 해석하고, 소유 회원이 지금도 인증 변환기를 통과하는지
     * (정지·삭제되지 않았는지)까지 본다. 둘 중 하나라도 실패하면 false 를 돌려준다.
     */
    private static boolean isUsable(JwtDecoder decoder, Converter<Jwt, AbstractAuthenticationToken> memberConverter,
            String token) {
        try {
            memberConverter.convert(decoder.decode(token));
            return true;
        } catch (JwtException | AuthenticationException e) {
            return false;
        }
    }

    /**
     * terre.jwt-secret 으로 서명한 토큰(HS256)만 받는 디코더(토큰 해석기)를 만들어요. 검증기는 붙이지 않은 기본형이에요.
     * 빈이 아니라 아래 {@link #activeJwtDecoder} 가 이걸 재료로 써요.
     */
    NimbusJwtDecoder jwtDecoder(TerreProperties props) {
        var key = new SecretKeySpec(props.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    /** 실제로 쓰는 디코더 빈. 기본 검증(만료 시각 등)에 허용 목록 검증을 더해, 폐기된 토큰도 거절해요. */
    @Bean
    JwtDecoder activeJwtDecoder(TerreProperties props, OAuth2TokenValidator<Jwt> accessTokenActiveValidator) {
        NimbusJwtDecoder decoder = jwtDecoder(props);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), accessTokenActiveValidator));
        return decoder;
    }

    /** 비밀번호는 BCrypt 로 암호화해서 저장해요. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
