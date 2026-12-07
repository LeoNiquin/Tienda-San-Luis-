# Tienda San Luis — OneSignal + Supabase

## Qué hace
- Los clientes registran su pedido directamente en `public.orders`; ya no se abre WhatsApp para enviar el pedido.
- Al insertarse un pedido, un webhook de Supabase llama a `notify-new-order`.
- La función envía una notificación OneSignal solo al usuario externo `bicenta-admin`.
- La base de datos y los pedidos permanecen en Supabase.

## 1. Configurar Android (OneSignal)
1. En OneSignal, abre **Settings → Push & In-App setup**.
2. Selecciona **Google Android (FCM)** y sigue el asistente.
3. Sube el **FCM Service Account JSON** generado desde Firebase Console → Project settings → Service accounts → Generate new private key.
4. Comprueba que el paquete Android sea `com.tiendasl.app`.
5. En OneSignal → **Audience → Subscriptions**, el teléfono del administrador debe aparecer después de instalar/abrir la APK, iniciar sesión como Bicenta y aceptar las notificaciones.

No publiques ni compartas el FCM Service Account JSON ni la REST API Key. No son archivos para el repositorio.

## 2. Configurar secretos en Supabase
En Supabase → **Edge Functions → Secrets**, agrega:
- `ONESIGNAL_APP_ID` = `f2dede6c-6d7c-4349-b9f1-0a0374caa288`
- `ONESIGNAL_REST_API_KEY` = REST API Key de OneSignal (Settings → Keys & IDs).
- `ORDER_WEBHOOK_SECRET` = una contraseña aleatoria larga creada por ti. Guarda ese mismo valor para el webhook.

La REST API Key y el secreto del webhook se introducen directamente en Supabase. No los pegues en GitHub ni en el chat.

## 3. Publicar la función
Publica `supabase/functions/notify-new-order/index.ts` como Edge Function llamada `notify-new-order`.

Si usas Supabase CLI:
```bash
supabase functions deploy notify-new-order --no-verify-jwt
supabase secrets set ONESIGNAL_APP_ID=f2dede6c-6d7c-4349-b9f1-0a0374caa288
supabase secrets set ONESIGNAL_REST_API_KEY=TU_REST_API_KEY
supabase secrets set ORDER_WEBHOOK_SECRET=TU_SECRETO_LARGO
```

La función valida el encabezado secreto propio (`x-order-webhook-secret`), por eso debe desplegarse con la verificación JWT de la plataforma desactivada. No dejes el endpoint sin el encabezado secreto.

## 4. Crear el webhook de pedidos
En Supabase → **Database → Webhooks → Create webhook**:
- Nombre: `notify-new-order`
- Tabla: `public.orders`
- Evento: solo **INSERT**
- Tipo: HTTP Request / POST
- URL: `https://jswbzmmfdktoujwpdqhu.supabase.co/functions/v1/notify-new-order`
- Header: `x-order-webhook-secret` = el mismo valor de `ORDER_WEBHOOK_SECRET`
- Content-Type: `application/json`

Guarda el webhook. No configures UPDATE ni DELETE para evitar avisos repetidos al cambiar el estado del pedido.

## 5. Prueba
1. Instala la nueva APK en el teléfono administrador.
2. Abre la app, entra como Bicenta y acepta las notificaciones.
3. Desde otro teléfono, crea un pedido de prueba.
4. Verifica que el pedido aparezca en Supabase → Table Editor → orders y que el teléfono administrador reciba el push.

La notificación push requiere que OneSignal tenga FCM configurado y que el teléfono administrador haya aceptado las notificaciones. El pedido se guarda en Supabase aunque el push no pueda entregarse.
