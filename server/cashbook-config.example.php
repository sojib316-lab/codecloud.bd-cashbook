<?php
// Copy this file one level ABOVE the cashbook folder as cashbook-config.php and fill in.
// token_hash = hash('sha256', 'your-long-random-token')  — the app/web use the plain token.
return [
    'db_host' => 'localhost',
    'db_name' => 'your_database',
    'db_user' => 'your_db_user',
    'db_pass' => 'your_db_password',
    'token_hash' => 'sha256-hash-of-your-token', // legacy single-token (optional)
    'mail_from' => 'no-reply@your-domain.example',
    'app_name' => 'CodeCloud.BD Cashbook',
];
