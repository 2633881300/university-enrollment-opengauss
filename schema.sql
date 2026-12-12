CREATE TABLE IF NOT EXISTS student (id varchar(16) PRIMARY KEY, name varchar(60) NOT NULL);
CREATE TABLE IF NOT EXISTS course (id varchar(16) PRIMARY KEY, title varchar(60) NOT NULL, credits smallint NOT NULL CHECK (credits BETWEEN 1 AND 10));
CREATE TABLE IF NOT EXISTS enrollment (
 student_id varchar(16) REFERENCES student(id),
 course_id varchar(16) REFERENCES course(id),
 grade smallint CHECK (grade BETWEEN 0 AND 100),
 PRIMARY KEY (student_id,course_id)
);
INSERT INTO student SELECT 'S001','林晨' WHERE NOT EXISTS (SELECT 1 FROM student WHERE id='S001');
INSERT INTO student SELECT 'S002','周宁' WHERE NOT EXISTS (SELECT 1 FROM student WHERE id='S002');
INSERT INTO student SELECT 'S003','陈雨' WHERE NOT EXISTS (SELECT 1 FROM student WHERE id='S003');
INSERT INTO course SELECT 'DB101','数据库系统原理',3 WHERE NOT EXISTS (SELECT 1 FROM course WHERE id='DB101');
INSERT INTO course SELECT 'CS102','数据结构',4 WHERE NOT EXISTS (SELECT 1 FROM course WHERE id='CS102');
INSERT INTO course SELECT 'CS206','操作系统',4 WHERE NOT EXISTS (SELECT 1 FROM course WHERE id='CS206');
