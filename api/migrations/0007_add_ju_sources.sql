-- Register University of Jammu (jammuuniversity.ac.in + coeju.com) official notice feeds
INSERT OR IGNORE INTO sources (id, site_key, display_name, source_url, enabled)
VALUES
    ('ju_announcements', 'ju', 'University of Jammu — Announcements & Notifications', 'https://www.jammuuniversity.ac.in/announcements', 1),
    ('ju_student_notifications', 'ju', 'University of Jammu — Student Notifications', 'https://www.jammuuniversity.ac.in/student/Notification', 1),
    ('ju_coe_exams', 'ju', 'University of Jammu — Controller of Examinations (COEJU)', 'https://www.coeju.com/', 1),
    ('ju_jobs_nonteaching', 'ju', 'University of Jammu — Non-Teaching & Technical Jobs', 'https://www.jammuuniversity.ac.in/jobsatju/non-teaching-staff-technical-staff', 1),
    ('ju_jobs_teaching', 'ju', 'University of Jammu — Teaching Staff Jobs', 'https://www.jammuuniversity.ac.in/jobsatju/teaching-staff', 1);
