#!/usr/bin/env bash
# 달빛거리 백엔드 EC2 첫 설치 (Ubuntu 24.04 LTS 기준). 한 번만 실행한다.
#   sudo bash ec2-setup.sh            → 이 서버의 공인 IP로 <IP>.sslip.io 주소를 만든다
#   sudo bash ec2-setup.sh my.domain  → 직접 정한 주소를 쓴다(DNS가 이 서버를 가리켜야 함)
#
# 하는 일: Java 21·nginx·certbot 설치, 메모리가 작으면 스왑 2GB, /opt/dalbit 폴더와 서비스 등록,
#          nginx(HTTPS) → 127.0.0.1:8080 연결, Let's Encrypt 무료 인증서 발급(자동 갱신).
# 앱 파일(app.jar)과 .env는 PC에서 deploy.ps1이 올린다.
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then echo "sudo bash ec2-setup.sh 로 실행해 주세요"; exit 1; fi

DOMAIN="${1:-}"
if [ -z "$DOMAIN" ]; then
  IP="$(curl -fsS https://checkip.amazonaws.com | tr -d '[:space:]')"
  DOMAIN="${IP//./-}.sslip.io"
fi
echo "== 서버 주소: https://$DOMAIN"

echo "== 패키지 설치"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y openjdk-21-jre-headless nginx certbot python3-certbot-nginx curl

echo "== 메모리가 2.5GB보다 작으면 스왑 2GB"
MEM_KB="$(grep MemTotal /proc/meminfo | awk '{print $2}')"
if [ "$MEM_KB" -lt 2600000 ] && [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "== 앱 사용자·폴더"
id dalbit >/dev/null 2>&1 || useradd --system --home /opt/dalbit --shell /usr/sbin/nologin dalbit
mkdir -p /opt/dalbit/data
touch /opt/dalbit/.env
chown -R dalbit:dalbit /opt/dalbit
chmod 700 /opt/dalbit
chmod 600 /opt/dalbit/.env

echo "== 서비스 등록(서버가 꺼져도 자동으로 다시 켜짐)"
cat > /etc/systemd/system/dalbit.service <<'UNIT'
[Unit]
Description=Dalbit Geori backend
After=network-online.target
Wants=network-online.target

[Service]
User=dalbit
WorkingDirectory=/opt/dalbit
ExecStart=/usr/bin/java -Xms256m -Xmx768m -jar /opt/dalbit/app.jar --spring.profiles.active=prod
Restart=always
RestartSec=5
SuccessExitStatus=143
Environment=TZ=Asia/Seoul

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable dalbit

echo "== nginx: https://$DOMAIN → 127.0.0.1:8080"
cat > /etc/nginx/sites-available/dalbit <<NGINX
server {
    listen 80;
    server_name $DOMAIN;
    client_max_body_size 5m;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_read_timeout 60s;
    }
}
NGINX
ln -sf /etc/nginx/sites-available/dalbit /etc/nginx/sites-enabled/dalbit
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl reload nginx

echo "== HTTPS 인증서(Let's Encrypt). 보안 그룹에서 80·443이 열려 있어야 해요"
certbot --nginx -d "$DOMAIN" --non-interactive --agree-tos --register-unsafely-without-email --redirect

echo
echo "설치 끝. 서버 주소: https://$DOMAIN"
echo "이제 PC에서 deploy.ps1로 앱과 .env를 올리세요."
echo "$DOMAIN" > /opt/dalbit/DOMAIN
