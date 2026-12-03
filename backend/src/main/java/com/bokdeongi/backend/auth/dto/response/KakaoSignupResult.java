package com.bokdeongi.backend.auth.dto.response;

/**
 * 카카오 신규 회원가입 및 자동 로그인 처리 결과.
 *
 * 회원가입 응답과 로그인 토큰 정보를 함께 전달한다.
 * 토큰은 컨트롤러에서 인증 쿠키로 설정한다.
 */
public record KakaoSignupResult(

        SignupResponse signupResponse,

        LoginResult loginResult

) {
}