<?php
// CodeCloud.BD Cashbook — sync API. Config lives one level above this folder: ../cashbook-config.php
declare(strict_types=1);
header('Content-Type: application/json; charset=utf-8');
header('X-Content-Type-Options: nosniff');

$configFile = dirname(__DIR__) . '/cashbook-config.php';
if (!is_file($configFile)) { http_response_code(500); echo json_encode(['ok'=>false,'error'=>'Not installed']); exit; }
$config = require $configFile;

// Token auth (Bearer). Config stores only the SHA-256 hash.
$auth = $_SERVER['HTTP_AUTHORIZATION'] ?? '';
if ($auth === '' && function_exists('apache_request_headers')) {
    foreach (apache_request_headers() as $k => $v) if (strcasecmp($k, 'Authorization') === 0) $auth = $v;
}
$token = preg_match('/^Bearer\s+(.+)$/i', trim($auth), $m) ? trim($m[1]) : '';
if ($token === '' || !hash_equals((string)($config['token_hash'] ?? ''), hash('sha256', $token))) {
    http_response_code(401); echo json_encode(['ok'=>false,'error'=>'Unauthorized']); exit;
}

try {
    $pdo = new PDO(
        'mysql:host=' . $config['db_host'] . ';dbname=' . $config['db_name'] . ';charset=utf8mb4',
        $config['db_user'], $config['db_pass'],
        [PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION, PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC]
    );
} catch (Throwable $e) { http_response_code(500); echo json_encode(['ok'=>false,'error'=>'Database error']); exit; }

$action = $_GET['action'] ?? '';
if ($action === 'ping') { echo json_encode(['ok'=>true,'message'=>'সার্ভার সংযোগ ঠিক আছে ✓']); exit; }

if ($action !== 'sync') { http_response_code(400); echo json_encode(['ok'=>false,'error'=>'Unknown action']); exit; }

$input = json_decode(file_get_contents('php://input') ?: '{}', true);
if (!is_array($input)) { http_response_code(400); echo json_encode(['ok'=>false,'error'=>'Bad JSON']); exit; }

$pdo->beginTransaction();
try {
    $upBook = $pdo->prepare(
        'INSERT INTO cash_books (uuid,name,created_at,updated_at,deleted) VALUES (:uuid,:name,:created,:updated,:deleted)
         ON DUPLICATE KEY UPDATE name=IF(VALUES(updated_at)>updated_at,VALUES(name),name),
           deleted=IF(VALUES(updated_at)>updated_at,VALUES(deleted),deleted),
           updated_at=GREATEST(updated_at,VALUES(updated_at))');
    foreach (($input['books'] ?? []) as $b) {
        if (empty($b['uuid'])) continue;
        $upBook->execute([':uuid'=>substr((string)$b['uuid'],0,64), ':name'=>substr((string)($b['name']??''),0,190),
            ':created'=>(int)($b['created_at']??0), ':updated'=>(int)($b['updated_at']??0), ':deleted'=>!empty($b['deleted'])?1:0]);
    }
    $upEntry = $pdo->prepare(
        'INSERT INTO cash_entries (uuid,book_uuid,amount,is_in,date_millis,remark,category,mode,contact,entry_by,updated_at,deleted)
         VALUES (:uuid,:book,:amount,:isin,:date,:remark,:cat,:mode,:contact,:by,:updated,:deleted)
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
        $upEntry->execute([':uuid'=>substr((string)$e['uuid'],0,64), ':book'=>substr((string)$e['book_uuid'],0,64),
            ':amount'=>(float)($e['amount']??0), ':isin'=>!empty($e['is_in'])?1:0, ':date'=>(int)($e['date_millis']??0),
            ':remark'=>substr((string)($e['remark']??''),0,500), ':cat'=>substr((string)($e['category']??''),0,190),
            ':mode'=>substr((string)($e['mode']??'Cash'),0,50), ':contact'=>substr((string)($e['contact']??''),0,190),
            ':by'=>substr((string)($e['entry_by']??''),0,190), ':updated'=>(int)($e['updated_at']??0), ':deleted'=>!empty($e['deleted'])?1:0]);
    }
    $pdo->commit();
} catch (Throwable $e) { $pdo->rollBack(); http_response_code(500); echo json_encode(['ok'=>false,'error'=>'Sync failed']); exit; }

$books = $pdo->query('SELECT uuid,name,created_at,updated_at,deleted FROM cash_books')->fetchAll();
$entries = $pdo->query('SELECT uuid,book_uuid,amount,is_in,date_millis,remark,category,mode,contact,entry_by,updated_at,deleted FROM cash_entries')->fetchAll();
foreach ($books as &$b) { $b['created_at']=(int)$b['created_at']; $b['updated_at']=(int)$b['updated_at']; $b['deleted']=(int)$b['deleted']; }
foreach ($entries as &$e) { $e['amount']=(float)$e['amount']; $e['is_in']=(int)$e['is_in']; $e['date_millis']=(int)$e['date_millis']; $e['updated_at']=(int)$e['updated_at']; $e['deleted']=(int)$e['deleted']; }
echo json_encode(['ok'=>true,'books'=>$books,'entries'=>$entries]);
