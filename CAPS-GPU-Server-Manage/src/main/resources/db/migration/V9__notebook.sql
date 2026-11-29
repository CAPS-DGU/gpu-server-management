-- 브라우저에서 여는 JupyterLab: 인스턴스마다 두 번째 역방향 터널 포트(EC2 루프백)를 배치할 때 정한다.
-- 활성 인스턴스끼리 겹치지 않게 하는 것은 SSH 터널 포트(V7)와 같다.
ALTER TABLE instance ADD COLUMN notebook_tunnel_port INT CHECK (notebook_tunnel_port BETWEEN 1024 AND 65535);
CREATE UNIQUE INDEX uq_instance_active_notebook_tunnel_port ON instance (notebook_tunnel_port)
    WHERE notebook_tunnel_port IS NOT NULL AND status IN ('REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING');
