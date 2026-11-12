package com.hpms.repository.auth;

import com.hpms.entity.auth.MfaRecoveryCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MfaRecoveryCodeRepository extends JpaRepository<MfaRecoveryCode, String> {

    Optional<MfaRecoveryCode> findByUser_UserIdAndCodeHashAndIsUsedFalse(String userId, String codeHash);

    long countByUser_UserIdAndIsUsedFalse(String userId);

    void deleteByUser_UserId(String userId);
}
