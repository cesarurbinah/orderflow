# Despliegue en un VPS

Para Ubuntu 24.04 con Docker y Nginx ya instalados, sin dominio: se accede por `https://<IP>`. Los comandos van como `root`.

## Primera vez

1. **Swap**, si `free -h` muestra 0 (evita que un pico de memoria mate otros servicios):

   ```bash
   fallocate -l 4G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
   echo '/swapfile none swap sw 0 0' >> /etc/fstab
   ```

2. **Código y secretos:**

   ```bash
   apt install -y jq
   git clone https://github.com/cesarurbinah/orderflow /opt/orderflow
   cd /opt/orderflow/orderflow-api
   ./deploy/gen-env.sh <IP> <correo-del-administrador>
   ```

3. **Imagen:** GitHub Actions la publica con cada push a `main`. La primera vez hay que hacer público el paquete en GitHub: perfil → *Packages* → `orderflow-api` → *Package settings* → *Change visibility*.

4. **Arrancar:**

   ```bash
   docker compose -f compose.prod.yaml up -d
   curl http://127.0.0.1:8090/actuator/health   # tarda cerca de un minuto en responder UP
   ```

5. **HTTPS.** El archivo indicado es el que atiende el puerto 80 con `server_name _;`. Se prueba primero contra el entorno de ensayo de Let's Encrypt:

   ```bash
   ./deploy/nginx.sh acme /etc/nginx/sites-enabled/carcredit
   ./deploy/cert.sh staging
   ./deploy/cert.sh issue
   ./deploy/nginx.sh site
   ```

6. **Tareas programadas y datos de demostración:**

   ```bash
   install -m 644 deploy/cron.d-orderflow /etc/cron.d/orderflow
   ./deploy/backup.sh
   ./deploy/seed-demo.sh
   ```

## Actualizar

Cuando el CI termine en verde:

```bash
cd /opt/orderflow && git pull
cd orderflow-api
docker compose -f compose.prod.yaml pull api
docker compose -f compose.prod.yaml up -d
```

Para volver a una versión anterior: `ORDERFLOW_IMAGE_TAG=<sha del commit> docker compose -f compose.prod.yaml up -d`.

## Grafana y correos

No se publican. Desde tu computador abre un túnel y deja la terminal abierta:

```bash
ssh -L 3000:127.0.0.1:3000 -L 8025:127.0.0.1:8025 root@<IP>
```

En el VPS, `docker compose -f compose.prod.yaml --profile monitoring up -d` levanta Prometheus y Grafana (<http://localhost:3000>, usuario `admin`). Los correos se ven en <http://localhost:8025>.

## Restaurar una copia

```bash
docker compose -f compose.prod.yaml stop api
docker compose -f compose.prod.yaml exec -T postgres sh -c 'dropdb -U orderflow orderflow && createdb -U orderflow orderflow'
gunzip -c /var/backups/orderflow/<archivo>.sql.gz | docker compose -f compose.prod.yaml exec -T postgres psql -U orderflow -q orderflow
docker compose -f compose.prod.yaml start api
```

## Limitaciones conocidas

- **Sin correo real:** las cuentas nacen verificadas y la recuperación de contraseña no llega al usuario. Con un proveedor SMTP hay que definir las variables `ORDERFLOW_SMTP_*` y `ORDERFLOW_VERIFICATION_REQUIRED=true`.
- **Certificado de IP:** dura unos 6 días. Si la renovación falla varios días seguidos, el sitio dejará de ser de confianza; revisa `/var/log/orderflow-cert.log`.
- **Un solo servidor:** las copias de seguridad quedan en el mismo disco.
