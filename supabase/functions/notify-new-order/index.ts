// Supabase Edge Function: notify-new-order
// Triggered by a Database Webhook on INSERT into public.orders.
// Required secrets: ONESIGNAL_APP_ID, ONESIGNAL_REST_API_KEY, ORDER_WEBHOOK_SECRET.
// The webhook must send x-order-webhook-secret and be configured with JWT verification disabled.

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") {
    return new Response("Method not allowed", { status: 405 });
  }

  const expectedSecret = Deno.env.get("ORDER_WEBHOOK_SECRET");
  const suppliedSecret = request.headers.get("x-order-webhook-secret");
  if (!expectedSecret || suppliedSecret !== expectedSecret) {
    return new Response("Unauthorized", { status: 401 });
  }

  try {
    const event = await request.json();
    if (event?.type !== "INSERT" || event?.schema !== "public" || event?.table !== "orders") {
      return Response.json({ ignored: true });
    }

    const order = event.record;
    if (!order?.id || !order?.customer_name) {
      return new Response("Invalid order payload", { status: 400 });
    }

    const appId = Deno.env.get("ONESIGNAL_APP_ID");
    const restApiKey = Deno.env.get("ONESIGNAL_REST_API_KEY");
    if (!appId || !restApiKey) {
      console.error("Missing OneSignal secrets");
      return new Response("Notification service is not configured", { status: 500 });
    }

    const amount = Number(order.total);
    const message = Number.isFinite(amount)
      ? `Pedido #${order.id} de ${order.customer_name}. Total: S/ ${amount.toFixed(2)}. Abre Tienda San Luis para prepararlo.`
      : `Nuevo pedido #${order.id} de ${order.customer_name}. Abre Tienda San Luis para prepararlo.`;

    const pushResponse = await fetch("https://api.onesignal.com/notifications", {
      method: "POST",
      headers: {
        "Content-Type": "application/json; charset=utf-8",
        "Authorization": `Key ${restApiKey}`,
      },
      body: JSON.stringify({
        app_id: appId,
        target_channel: "push",
        include_aliases: { external_id: ["bicenta-admin"] },
        headings: { es: "🛒 Nuevo pedido · Tienda San Luis" },
        contents: { es: message },
        data: { order_id: order.id },
      }),
    });

    const resultText = await pushResponse.text();
    if (!pushResponse.ok) {
      console.error("OneSignal rejected notification:", pushResponse.status, resultText);
      return new Response("OneSignal notification failed", { status: 502 });
    }

    return new Response(resultText || '{"sent":true}', {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  } catch (error) {
    console.error("notify-new-order failed:", error);
    return new Response("Internal server error", { status: 500 });
  }
});
