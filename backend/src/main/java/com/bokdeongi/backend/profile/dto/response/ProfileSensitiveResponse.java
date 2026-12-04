package com.bokdeongi.backend.profile.dto.response;

import java.util.List;

/**
 * 로그인한 회원 본인의 민감정보 조회 응답.
 */
public record ProfileSensitiveResponse(

        boolean sensitiveAgreed,

        List<String> sensitiveCodes

) {

    @Override
    public String toString() {
        return "ProfileSensitiveResponse[sensitive data redacted]";
    }
}