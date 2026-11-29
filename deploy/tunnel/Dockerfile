# GPU 서버의 runner가 인스턴스마다 여는 역방향 SSH 터널(ssh -N -R)을 받는 sshd.
# 장비 계정(tfx-node-<이름>)은 keys/의 공개 키로만 로그인하고, 셸 없이 EC2 루프백에 포트를 여는 것만 할 수 있다.
FROM alpine:3.22
RUN apk add --no-cache openssh-server
COPY sshd_config /etc/ssh/sshd_config
COPY entrypoint.sh /entrypoint.sh
RUN chmod 0755 /entrypoint.sh
EXPOSE 2223
ENTRYPOINT ["/entrypoint.sh"]
