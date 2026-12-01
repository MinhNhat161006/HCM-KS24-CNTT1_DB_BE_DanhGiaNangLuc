-- I2. Suất chiếu phim hành động từ 04/12 đến 06/12 (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
SELECT   m.title,
         r.name AS room_name,
         s.start_time
FROM     showtimes AS s
         INNER JOIN
         movies AS m
         ON m.id = s.movie_id
         INNER JOIN
         rooms AS r
         ON r.id = s.room_id
WHERE    m.genre = 'ACTION'
         AND s.start_time >= '2026-12-04 00:00:00'
         AND s.start_time < '2026-12-07 00:00:00'
ORDER BY s.start_time ASC, room_name ASC;