package com.hpms.controller.common;

import com.hpms.constant.AuthConstants;
import com.hpms.service.encounter.Caller;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Lets a controller method declare a {@link Caller} parameter and receive the user of the request, read from the
 * claims of the access token. The one place that knows the names of the claims, so no controller reads them itself.
 *
 * <p>It is also a {@link WebMvcConfigurer} that registers itself, so that a controller test which loads only the web
 * layer finds it too.
 */
@Component
public class CallerArgumentResolver implements HandlerMethodArgumentResolver, WebMvcConfigurer {

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return Caller.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new IllegalStateException("A Caller was asked for on a request that has no access token");
        }
        return callerFrom(jwt);
    }

    /** A token without a department claim (a receptionist's) gives no departments. */
    static Caller callerFrom(Jwt jwt) {
        List<String> departments = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        return new Caller(jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_ROLE),
                departments == null ? List.of() : departments);
    }
}
