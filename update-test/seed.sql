-- What a person could have in the app, for the songs that the latest release has just found. Runs in
-- the database of that release, so it needs a change only after a release that has new tables or
-- columns. The check says which tables this leaves empty.

INSERT INTO Favorite (songKey, addedAt)
SELECT "key", 1700000000000 + rowid FROM Song WHERE track = 1
UNION ALL SELECT 'gone', 7;

-- 300 plays, an hour apart, of all songs in turn and of one whose file is gone.
WITH RECURSIVE
    number(n) AS (SELECT 0 UNION ALL SELECT n + 1 FROM number WHERE n < 299),
    heard(n, "key", title, artist, album, albumArtist, durationMs) AS (
        SELECT ROW_NUMBER() OVER (ORDER BY path) - 1, "key", title, artist, album, albumArtist,
            durationMs FROM Song
        UNION ALL SELECT COUNT(*), 'gone', 'Lost †', 'Nobody', 'Nowhere', 'Nobody', 60000 FROM Song
    )
INSERT INTO Play (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
SELECT "key", 1700000000000 + number.n * 3600000, durationMs * (number.n % 10 + 1) / 10, durationMs,
    title, artist, album, albumArtist
FROM number JOIN heard ON heard.n = number.n % (SELECT COUNT(*) FROM heard);

INSERT INTO Playlist (id, name, createdAt, changedAt, position)
VALUES (1, 'Backwards', 1, 4, 5), (2, '†††', 2, 3, -1);
INSERT INTO PlaylistSong
    (playlistId, position, songKey, lastPath, lastTitle, lastArtist, lastAlbum, addedAt)
SELECT 1, 2 * ROW_NUMBER() OVER (ORDER BY path DESC), "key", path, title, artist, album, rowid
FROM Song;
INSERT INTO PlaylistSong
    (playlistId, position, songKey, lastPath, lastTitle, lastArtist, lastAlbum, addedAt)
VALUES (2, 1, 'gone', '/gone', 'Lost †', 'Nobody', 'Nowhere', 5);
-- Twice the same one.
INSERT INTO PlaylistSong
    (playlistId, position, songKey, lastPath, lastTitle, lastArtist, lastAlbum, addedAt)
SELECT 2, 2 + n, "key", path, title, artist, album, 6
FROM (SELECT * FROM Song ORDER BY path LIMIT 1) JOIN (SELECT 0 AS n UNION SELECT 1);

INSERT INTO ImportedSong (id, songKey, title, artist, album, albumArtist, durationMs, lastPlayedAt)
SELECT rowid, "key", title, artist, album, albumArtist, durationMs, 1600000000000 + rowid FROM Song;
INSERT INTO ImportedPlays (songId, year, month, plays)
SELECT id, 2019, 1 + id % 12, 3 + id FROM ImportedSong
UNION ALL SELECT id, 0, 0, 2 FROM ImportedSong;

-- Shuffled, in the middle of the third song. The app may have saved an empty queue already.
INSERT INTO QueueItem (original, position, songPath)
SELECT 1, ROW_NUMBER() OVER (ORDER BY path) - 1, path FROM Song
UNION ALL SELECT 0, ROW_NUMBER() OVER (ORDER BY title, path) - 1, path FROM Song;
INSERT OR REPLACE INTO QueueState (id, "index", positionMs, repeatMode) VALUES (0, 2, 1500, 2);

INSERT INTO loudness (path, size, modified, trackLufs, trackPeak, albumLufs, albumPeak)
SELECT path, size, modified, -11.5, 0.9, -12.25, 0.95 FROM Song;
INSERT INTO GenreLookup (albumId, checkedAt) VALUES ('album', 1700000000000);
INSERT INTO FoundGenre (albumId, "key", name, votes) VALUES ('album', 'witch house', 'Witch House', 4);
INSERT INTO GenreChoice (genreKey, familyKey) VALUES ('witch house', 'electronic');
INSERT INTO Popularity (recordingId, listens, checkedAt) VALUES ('recording', 12345, 1700000000000);
