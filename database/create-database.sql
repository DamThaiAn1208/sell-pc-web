-- Run once in HeidiSQL as a user allowed to create databases.
-- Flyway applies the versioned schema at the first application startup.
CREATE DATABASE IF NOT EXISTS pcspace_db
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
