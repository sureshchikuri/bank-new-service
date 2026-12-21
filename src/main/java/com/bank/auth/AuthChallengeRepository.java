package com.bank.auth;

import org.springframework.data.jpa.repository.JpaRepository;

interface AuthChallengeRepository extends JpaRepository<AuthChallenge, Long> {}
