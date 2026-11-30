import io

src = open(r'sql/cloud_init.sql', encoding='utf-8').read()
lines = src.splitlines(keepends=True)
idx = next(i for i, l in enumerate(lines) if l.startswith('INSERT INTO'))
schema_part = ''.join(lines[:idx])
seed_part = ''.join(lines[idx:])

schema_keep = []
for line in schema_part.splitlines(keepends=True):
    t = line.strip()
    if t.startswith('/*!') and t.endswith('*/;'):
        continue          # mysqldump 的可执行注释，云端跑不到，直接丢
    schema_keep.append(line)

hdr = ('-- 云端建库：10 张表 + 4 个视图（由 sql/cloud_init.sql 自动切分生成，勿手改）\n'
       'SET NAMES utf8mb4;\n'
       'SET FOREIGN_KEY_CHECKS=0;\n\n')
open(r'src/main/resources/db/cloud_schema.sql', 'w', encoding='utf-8', newline='\n').write(
    hdr + ''.join(schema_keep).rstrip() + '\n\nSET FOREIGN_KEY_CHECKS=1;\n')

seed_hdr = ('-- 云端初始数据（由 sql/cloud_init.sql 自动切分生成，勿手改）\n'
            'SET NAMES utf8mb4;\n'
            'SET FOREIGN_KEY_CHECKS=0;\n\n')
open(r'src/main/resources/db/cloud_seed.sql', 'w', encoding='utf-8', newline='\n').write(
    seed_hdr + seed_part.rstrip() + '\n\nSET FOREIGN_KEY_CHECKS=1;\n')

s1 = open(r'src/main/resources/db/cloud_schema.sql', encoding='utf-8').read()
s2 = open(r'src/main/resources/db/cloud_seed.sql', encoding='utf-8').read()
print('schema 行数', len(s1.splitlines()), '字符', len(s1))
print('seed 行数', len(s2.splitlines()), '字符', len(s2))
print('schema 含 CREATE TABLE', s1.count('CREATE TABLE'), '含 VIEW', s1.count('CREATE OR REPLACE VIEW'))
print('seed 含 INSERT', s2.count('INSERT INTO'), '含 ALTER', s2.count('ALTER TABLE'))
print('seed 第 5 行:', s2.splitlines()[4][:70])
