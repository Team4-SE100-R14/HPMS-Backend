package com.hpms.repository;

import com.hpms.entity.auth.Session;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionRepository extends JpaRepository<Session, String> {
}
