<?php
// CodeCloud.BD Cashbook — sync API. Config lives one level above this folder: ../cashbook-config.php
declare(strict_types=1);
header('Content-Type: application/json; charset=utf-8');
header('X-Content-Type-Options: nosniff');

$configFile = dirname(__DIR__) . '/cashbook-config.php';
if (!is_file($configFile)) { http_response_code(500); echo json_encode(['ok'=>false,'error'=>'Not installed']); exit; }
$config = require $configFile;

function fail(int $code, string $msg): void { http_response_code($code); echo json_encode(['ok'=>false,'error'=>$msg]); exit; }
function body(): array { $i=json_decode(file_get_contents('php://input')?:'{}',true); return is_array($i)?$i:[]; }
function bearer(): string { $a=$_SERVER['HTTP_AUTHORIZATION']??''; if($a===''&&function_exists('apache_request_headers')){foreach(apache_request_headers() as $k=>$v) if(strcasecmp($k,'Authorization')===0)$a=$v;} return preg_match('/^Bearer\s+(.+)$/i',trim($a),$m)?trim($m[1]):''; }

try {
    $pdo = new PDO(
        'mysql:host=' . $config['db_host'] . ';dbname=' . $config['db_name'] . ';charset=utf8mb4',
        $config['db_user'], $config['db_pass'],
        [PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION, PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC]
    );
} catch (Throwable $e) { fail(500,'Database error'); }

$action = $_GET['action'] ?? '';

// ---- Accounts: register / verify / resend / login (public) ----
if (in_array($action,['register','verify','resend','login'],true)) {
    $in=body(); $email=strtolower(trim((string)($in['email']??'')));
    if (!filter_var($email,FILTER_VALIDATE_EMAIL)) fail(400,'সঠিক ইমেইল দিন');
    $sendCode=function(array $u) use ($pdo,$config,$email): void {
        $code=str_pad((string)random_int(0,999999),6,'0',STR_PAD_LEFT);
        $pdo->prepare('UPDATE cash_users SET verify_code_hash=?,verify_expires=?,verify_attempts=0 WHERE id=?')
            ->execute([hash('sha256',$code),time()+1800,$u['id']]);
        $from=(string)($config['mail_from']??'no-reply@localhost');
        $app=(string)($config['app_name']??'Cashbook');
        @mail($email,"$app verification code: $code",
            "Your $app verification code is: $code\nIt expires in 30 minutes.\nIf you did not request this, ignore this email.",
            "From: $app <$from>\r\nContent-Type: text/plain; charset=utf-8");
    };
    $find=function() use ($pdo,$email){ $q=$pdo->prepare('SELECT * FROM cash_users WHERE email=?'); $q->execute([$email]); return $q->fetch()?:null; };
    if ($action==='register') {
        $pass=(string)($in['password']??''); $name=substr(trim((string)($in['name']??'')),0,190);
        if (strlen($pass)<6) fail(400,'পাসওয়ার্ড কমপক্ষে ৬ অক্ষর');
        $u=$find();
        if ($u && (int)$u['verified']===1) fail(409,'এই ইমেইলে অ্যাকাউন্ট আছে — লগিন করুন');
        if ($u) { $pdo->prepare('UPDATE cash_users SET name=?,password_hash=? WHERE id=?')->execute([$name,password_hash($pass,PASSWORD_DEFAULT),$u['id']]); }
        else { $pdo->prepare('INSERT INTO cash_users(name,email,password_hash,created_at) VALUES(?,?,?,?)')->execute([$name,$email,password_hash($pass,PASSWORD_DEFAULT),time()]); $u=$find(); }
        $sendCode($u); echo json_encode(['ok'=>true,'message'=>'ভেরিফিকেশন কোড ইমেইলে পাঠানো হয়েছে']); exit;
    }
    if ($action==='resend') { $u=$find(); if($u&&(int)$u['verified']!==1)$sendCode($u); echo json_encode(['ok'=>true,'message'=>'কোড আবার পাঠানো হয়েছে']); exit; }
    if ($action==='verify') {
        $u=$find(); $code=trim((string)($in['code']??''));
        if (!$u) fail(404,'অ্যাকাউন্ট পাওয়া যায়নি');
        if ((int)$u['verified']===1) { echo json_encode(['ok'=>true,'message'=>'ইতিমধ্যে ভেরিফাইড']); exit; }
        if (time()>(int)$u['verify_expires']) fail(400,'কোডের মেয়াদ শেষ — আবার পাঠান');
        if ((int)$u['verify_attempts']>=5) fail(429,'অনেকবার ভুল কোড — নতুন কোড নিন');
        if (!hash_equals((string)$u['verify_code_hash'],hash('sha256',$code))) {
            $pdo->prepare('UPDATE cash_users SET verify_attempts=verify_attempts+1 WHERE id=?')->execute([$u['id']]);
            fail(400,'ভুল কোড');
        }
        $pdo->prepare("UPDATE cash_users SET verified=1,verify_code_hash='' WHERE id=?")->execute([$u['id']]);
        echo json_encode(['ok'=>true,'message'=>'ইমেইল ভেরিফাই হয়েছে ✓ এখন লগিন করুন']); exit;
    }
    // login
    $u=$find();
    if (!$u || !password_verify((string)($in['password']??''),(string)$u['password_hash'])) fail(401,'ইমেইল বা পাসওয়ার্ড ভুল');
    if ((int)$u['verified']!==1) fail(403,'আগে ইমেইল ভেরিফাই করুন');
    $token=bin2hex(random_bytes(32));
    $pdo->prepare('INSERT INTO cash_sessions(token_hash,user_id,expires_at) VALUES(?,?,?)')
        ->execute([hash('sha256',$token),$u['id'],time()+180*86400]);
    echo json_encode(['ok'=>true,'token'=>$token,'name'=>$u['name'],'email'=>$u['email'],'message'=>'লগিন হয়েছে ✓']); exit;
}

// ---- Authenticated: session token (per-user) or legacy config token (user 0) ----
$token=bearer(); $userId=null;
if ($token!=='') {
    $q=$pdo->prepare('SELECT user_id FROM cash_sessions WHERE token_hash=? AND expires_at>?');
    $q->execute([hash('sha256',$token),time()]); $row=$q->fetch();
    if ($row) $userId=(int)$row['user_id'];
    elseif (!empty($config['token_hash']) && hash_equals((string)$config['token_hash'],hash('sha256',$token))) $userId=0;
}
if ($userId===null) fail(401,'Unauthorized');
if ($action==='logout') { $pdo->prepare('DELETE FROM cash_sessions WHERE token_hash=?')->execute([hash('sha256',$token)]); echo json_encode(['ok'=>true]); exit; }

if ($action === 'ping') { echo json_encode(['ok'=>true,'message'=>'সার্ভার সংযোগ ঠিক আছে ✓']); exit; }

if ($action !== 'sync') { http_response_code(400); echo json_encode(['ok'=>false,'error'=>'Unknown action']); exit; }

$input = json_decode(file_get_contents('php://input') ?: '{}', true);
if (!is_array($input)) { http_response_code(400); echo json_encode(['ok'=>false,'error'=>'Bad JSON']); exit; }

$pdo->beginTransaction();
try {
    $upBook = $pdo->prepare(
        'INSERT INTO cash_books (user_id,uuid,name,created_at,updated_at,deleted) VALUES (:uid,:uuid,:name,:created,:updated,:deleted)
         ON DUPLICATE KEY UPDATE name=IF(VALUES(updated_at)>updated_at,VALUES(name),name),
           deleted=IF(VALUES(updated_at)>updated_at,VALUES(deleted),deleted),
           updated_at=GREATEST(updated_at,VALUES(updated_at))');
    foreach (($input['books'] ?? []) as $b) {
        if (empty($b['uuid'])) continue;
        $upBook->execute([':uid'=>$userId,':uuid'=>substr((string)$b['uuid'],0,64), ':name'=>substr((string)($b['name']??''),0,190),
            ':created'=>(int)($b['created_at']??0), ':updated'=>(int)($b['updated_at']??0), ':deleted'=>!empty($b['deleted'])?1:0]);
    }
    $upEntry = $pdo->prepare(
        'INSERT INTO cash_entries (user_id,uuid,book_uuid,amount,is_in,date_millis,remark,category,mode,contact,entry_by,updated_at,deleted)
         VALUES (:uid,:uuid,:book,:amount,:isin,:date,:remark,:cat,:mode,:contact,:by,:updated,:deleted)
         ON DUPLICATE KEY UPDATE
           book_uuid=IF(VALUES(updated_at)>updated_at,VALUES(book_uuid),book_uuid),
           amount=IF(VALUES(updated_at)>updated_at,VALUES(amount),amount),
           is_in=IF(VALUES(updated_at)>updated_at,VALUES(is_in),is_in),
           date_millis=IF(VALUES(updated_at)>updated_at,VALUES(date_millis),date_millis),
           remark=IF(VALUES(updated_at)>updated_at,VALUES(remark),remark),
           category=IF(VALUES(updated_at)>updated_at,VALUES(category),category),
           mode=IF(VALUES(updated_at)>updated_at,VALUES(mode),mode),
           contact=IF(VALUES(updated_at)>updated_at,VALUES(contact),contact),
           entry_by=IF(VALUES(updated_at)>updated_at,VALUES(entry_by),entry_by),
           deleted=IF(VALUES(updated_at)>updated_at,VALUES(deleted),deleted),
           updated_at=GREATEST(updated_at,VALUES(updated_at))');
    foreach (($input['entries'] ?? []) as $e) {
        if (empty($e['uuid']) || empty($e['book_uuid'])) continue;
        $upEntry->execute([':uid'=>$userId,':uuid'=>substr((string)$e['uuid'],0,64), ':book'=>substr((string)$e['book_uuid'],0,64),
            ':amount'=>(float)($e['amount']??0), ':isin'=>!empty($e['is_in'])?1:0, ':date'=>(int)($e['date_millis']??0),
            ':remark'=>substr((string)($e['remark']??''),0,500), ':cat'=>substr((string)($e['category']??''),0,190),
            ':mode'=>substr((string)($e['mode']??'Cash'),0,50), ':contact'=>substr((string)($e['contact']??''),0,190),
            ':by'=>substr((string)($e['entry_by']??''),0,190), ':updated'=>(int)($e['updated_at']??0), ':deleted'=>!empty($e['deleted'])?1:0]);
    }
    $pdo->commit();
} catch (Throwable $e) { $pdo->rollBack(); http_response_code(500); echo json_encode(['ok'=>false,'error'=>'Sync failed']); exit; }

$q=$pdo->prepare('SELECT uuid,name,created_at,updated_at,deleted FROM cash_books WHERE user_id=?'); $q->execute([$userId]); $books=$q->fetchAll();
$q=$pdo->prepare('SELECT uuid,book_uuid,amount,is_in,date_millis,remark,category,mode,contact,entry_by,updated_at,deleted FROM cash_entries WHERE user_id=?'); $q->execute([$userId]); $entries=$q->fetchAll();
foreach ($books as &$b) { $b['created_at']=(int)$b['created_at']; $b['updated_at']=(int)$b['updated_at']; $b['deleted']=(int)$b['deleted']; }
foreach ($entries as &$e) { $e['amount']=(float)$e['amount']; $e['is_in']=(int)$e['is_in']; $e['date_millis']=(int)$e['date_millis']; $e['updated_at']=(int)$e['updated_at']; $e['deleted']=(int)$e['deleted']; }
echo json_encode(['ok'=>true,'books'=>$books,'entries'=>$entries]);
