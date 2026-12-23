# Política de seguridad

## Versiones soportadas

wifipad está en desarrollo y todavía no tiene releases. Solo se mantiene la rama `main`.

## Reportar una vulnerabilidad

**No abras un issue público.** Usá el reporte privado de GitHub: pestaña [Security](https://github.com/EGCGAP04/wifipad/security) → *Report a vulnerability*.

Incluí, si podés:

- Qué componente afecta (`:server`, `:app` o `:protocol`).
- Cómo reproducirlo y qué impacto tiene.

## Alcance

wifipad está pensado para usarse en una red local de confianza. El protocolo UDP **no tiene autenticación ni cifrado**: cualquier equipo de la red que llegue al puerto del servidor puede mandar paquetes válidos. Además, para que la app encuentre la PC:

- El servidor le dice el nombre de la PC, y si hay un celular conectado, a cualquiera que pregunte.
- La app muestra lo que contesta la red: otro equipo puede aparecer en la lista con el nombre de tu PC. Si lo elegís, recibe lo que hacés con el control (lo que tocás y, si lo activaste, cómo movés el celular), y nada más.

Son limitaciones conocidas, no vulnerabilidades. Igual son bienvenidos los reportes sobre, por ejemplo:

- Paquetes que hagan fallar o colgar al servidor o a la app, o que dejen botones trabados.
- Problemas con los permisos de `/dev/uinput` o con la regla de `udev`.
