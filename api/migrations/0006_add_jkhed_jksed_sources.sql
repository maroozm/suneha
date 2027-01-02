-- Register J&K Higher Education Department (JKHED) and J&K School Education Department (JKSED) sources
INSERT OR IGNORE INTO sources (id, site_key, display_name, source_url, enabled)
VALUES
    ('jkhed_notifications', 'jkhed', 'JKHED — Notifications', 'https://highereducation.jk.gov.in/notification.html', 1),
    ('jkhed_orders', 'jkhed', 'JKHED — Government Orders', 'https://highereducation.jk.gov.in/order.html', 1),
    ('jksed_orders', 'jksed', 'JKSED — Government Orders', 'https://schooleducation.jk.gov.in/gOrder2026.html', 1),
    ('jksed_notifications', 'jksed', 'JKSED — Notifications', 'https://schooleducation.jk.gov.in/notification.html', 1),
    ('jksed_circulars', 'jksed', 'JKSED — Circulars & Notices', 'https://schooleducation.jk.gov.in/circular.html', 1),
    ('jksed_home', 'jksed', 'JKSED — Homepage Flash & Alerts', 'https://schooleducation.jk.gov.in/home.html', 1);
