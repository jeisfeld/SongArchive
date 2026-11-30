FROM mariadb:11.8 AS database

COPY --chmod=644 tests/web/fixture.sql /docker-entrypoint-initdb.d/01-fixture.sql

FROM python:3.13-slim-trixie AS importer-runtime

FROM php:8.4-apache AS site

RUN docker-php-ext-install mysqli \
    && htpasswd -bc /etc/apache2/songarchive-test-users fixture fixture-password

COPY --from=importer-runtime /usr/local/bin/python3* /usr/local/bin/
COPY --from=importer-runtime /usr/local/lib/libpython3*.so* /usr/local/lib/
COPY --from=importer-runtime /usr/local/lib/python3.13/ /usr/local/lib/python3.13/

COPY tests/web/archive.conf /etc/apache2/conf-enabled/songarchive-test.conf
COPY web/ /var/www/html/
COPY tests/web/db_config.php /var/www/html/db_config.php
COPY tests/web/chants-document.xml /tmp/chants-fixture/word/document.xml

RUN mkdir -p /var/www/html/img/songs /var/www/html/audio/songs \
    && for filename in river river-alternate 'private rehearsal'; do printf 'fixture audio for %s' "$filename" > "/var/www/html/audio/songs/$filename.mp3"; done \
    && cp /var/www/html/img/heilsame_lieder_grafik2.jpg /var/www/html/img/songs/river.jpg \
    && for filename in invalid private text-only; do cp /var/www/html/img/songs/river.jpg "/var/www/html/img/songs/$filename.jpg"; done \
    && cd /tmp/chants-fixture && python3 -m zipfile -c /var/www/html/Chants.docx word \
    && php -r '$zip = new PharData("/var/www/html/chords.zip"); foreach (glob("/var/www/html/img/songs/*.jpg") as $image) { $zip->addFile($image, basename($image)); }' \
    && chmod -R a+rX /var/www/html \
    && chmod a+r /etc/apache2/conf-enabled/songarchive-test.conf
