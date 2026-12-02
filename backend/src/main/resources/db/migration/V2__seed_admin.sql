-- Seed: Create default admin user (password: Admin123!)
-- BCrypt hash for 'Admin123!' generated with strength 12
INSERT INTO users (id, email, phone, password_hash, role, full_name, city, is_active, is_email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'admin@stroycheck.kz',
    '+77000000001',
    '$2a$12$LJ3m4ys1GJn2XdFMHRqJxeai7BITtNR8Y7FZz0GghJkz/Q3.lC0nO',
    'ADMIN',
    'Администратор StroyCheck',
    'Алматы',
    true,
    true
);
