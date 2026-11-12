package com.hpms.repository.auth;

import com.hpms.entity.auth.UserAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, String> {

    Optional<UserAccount> findByUsername(String username);

    /**
     * Loads the account and locks its row until the transaction ends, so two requests that change the same
     * user's recovery codes at once run one after the other instead of both inserting a full set.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where u.userId = :userId")
    Optional<UserAccount> findByIdForUpdate(@Param("userId") String userId);
}
