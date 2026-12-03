#!/usr/bin/env python3
"""TagForce-Duo UI texts in French, Italian and Spanish, and the check of all five languages.

`tf3_strings.py write RES` writes values-fr/it/es/tagforce3.xml in the order of the English file.
`tf3_strings.py check RES` (also run by the host tests) checks that the five files (values, values-de,
values-fr, values-it, values-es) hold exactly the same keys and plural quantities, that every text has
the same format arguments as the English one, that nothing is empty, and that apostrophes and quotes
are escaped the way Android resources need it, and that the updater's buttons and main menu notice
stay short enough for one line (LIMITS).

Terms follow the game's own texts in each language (card archive DLG_Text, menu tables of the disc):
the game keeps the English phase names (Draw Phase …), "Life Points"/LP, "Deck", "Extra Deck", "Side
Deck" (Spanish "Deck Extra"), uses "Recette/Ricetta/Receta" for deck recipes, "Charger une Recette /
Carica Ricetta / Cargar Receta", "Liste des Cartes Interdites/Limitées / Lista di Carte
Proibite/Limitate / Lista de Cartas Prohibidas/Limitadas", "Amitié/Amicizia/Amistad", the names of its
main menu ("Menu principal / Menu Principale / Menú Principal", "Mode aventure / Modalità Storia / Modo
Historia", "Sélection de la langue / Parametri lingua / Ajustes del idioma"), the option names of its
options menu and the informal tu/tú.
"""
import re
import sys
from pathlib import Path

LANGUAGES = ('fr', 'it', 'es')

# key: (French, Italian, Spanish). Plain text; write() escapes ' and " for Android.
T = {
    'title': ('Duel', 'Duello', 'Duelo'),
    'description': ('Tag Force 3 · détails des cartes, LP et tour', 'Tag Force 3 · dettagli delle carte, LP e turno',
                    'Tag Force 3 · detalles de cartas, LP y turno'),
    'settings': ('Paramètres', 'Impostazioni', 'Ajustes'),
    'back': ('Retour', 'Indietro', 'Atrás'),
    'cancel': ('Annuler', 'Annulla', 'Cancelar'),
    'own_lp': ('Ton côté · LP', 'Il tuo lato · LP', 'Tu lado · LP'),
    'opponent_lp': ('Adversaire · LP', 'Avversario · LP', 'Oponente · LP'),
    'turn': ('Tour %1$d', 'Turno %1$d', 'Turno %1$d'),
    'turn_unknown': ('Tour —', 'Turno —', 'Turno —'),
    'own_side': ('À toi de jouer', 'Tocca a te', 'Te toca jugar'),
    'opponent_side': ("À l'adversaire de jouer", "Tocca all'avversario", 'Le toca al oponente'),
    'unknown_side': ('Joueur actif inconnu', 'Giocatore di turno sconosciuto', 'Jugador activo desconocido'),
    'ready': ('Prêt pour un Duel', 'Pronto per un Duello', 'Listo para un Duelo'),
    'duel_finished': ('Duel terminé', 'Duello terminato', 'Duelo terminado'),
    'sequence': ('Cinématique', 'Filmato', 'Cinemática'),
    'paused': ('Pause', 'Pausa', 'Pausa'),
    'phase_draw': ('Draw Phase', 'Draw Phase', 'Draw Phase'),
    'phase_standby': ('Standby Phase', 'Standby Phase', 'Standby Phase'),
    'phase_main1': ('Main Phase 1', 'Main Phase 1', 'Main Phase 1'),
    'phase_battle': ('Battle Phase', 'Battle Phase', 'Battle Phase'),
    'phase_main2': ('Main Phase 2', 'Main Phase 2', 'Main Phase 2'),
    'phase_end': ('End Phase', 'End Phase', 'End Phase'),
    'phase_unknown': ('Phase inconnue', 'Fase sconosciuta', 'Fase desconocida'),
    'no_selection': ('Aucune carte sélectionnée', 'Nessuna carta selezionata', 'Ninguna carta seleccionada'),
    'card_loading': ('Chargement de la carte…', 'Caricamento della carta…', 'Cargando carta…'),
    'card_failed': ('Détails de la carte indisponibles', 'Dettagli della carta non disponibili', 'Detalles de la carta no disponibles'),
    'art_loading': ("Chargement de l'illustration…", "Caricamento dell'illustrazione…", 'Cargando ilustración…'),
    'art_invalid': ('Illustration indisponible', 'Illustrazione non disponibile', 'Ilustración no disponible'),
    'art_io': ("L'illustration n'a pas pu être lue sur le disque", "Impossibile leggere l'illustrazione dal disco",
               'No se pudo leer la ilustración del disco'),
    'zoom_art': ("Agrandir l'illustration de %1$s", "Ingrandisci l'illustrazione di %1$s", 'Ampliar la ilustración de %1$s'),
    'close_zoom': ("Fermer l'illustration agrandie", "Chiudi l'illustrazione ingrandita", 'Cerrar la ilustración ampliada'),
    'card_values': ('Valeurs de la carte · ATK %1$s · DEF %2$s', 'Valori della carta · ATK %1$s · DEF %2$s',
                    'Valores de la carta · ATK %1$s · DEF %2$s'),
    'level': ('Niveau %1$d', 'Livello %1$d', 'Nivel %1$d'),
    'unsupported': ("Cette révision du disque n'est pas prise en charge.", 'Questa revisione del disco non è supportata.',
                    'Esta revisión del disco no es compatible.'),
    'disc_invalid': ("Les fichiers du disque ne correspondent pas à l'édition vérifiée.",
                     "I file del disco non corrispondono all'edizione verificata.",
                     'Los archivos del disco no coinciden con la edición verificada.'),
    'disc_io_retry': ('Lecture du disque impossible. Nouvel essai…', 'Impossibile leggere il disco. Nuovo tentativo…',
                      'No se pudo leer el disco. Reintentando…'),
    'disc_io_failed': ('Lecture du disque impossible. Touche pour réessayer.', 'Impossibile leggere il disco. Tocca per riprovare.',
                       'No se pudo leer el disco. Toca para reintentar.'),
    'disc_worker': ('Les données du jeu n\'ont pas pu être traitées. Touche pour réessayer.',
                    'Impossibile elaborare i dati del gioco. Tocca per riprovare.',
                    'No se pudieron procesar los datos del juego. Toca para reintentar.'),
    'disc_loading': ('Vérification des fichiers du jeu…', 'Verifica dei file del gioco…', 'Verificando los archivos del juego…'),
    'watch_failed': ("L'observation du Duel n'a pas pu démarrer.", "Impossibile avviare l'osservazione del Duello.",
                     'No se pudo iniciar la observación del Duelo.'),
    'savedata': ('Importer / exporter une sauvegarde', 'Importa / esporta salvataggio', 'Importar / exportar partida'),
    'savedata_help': ("Dans le menu principal de l'émulateur, sous « Sauvegardes Tag Force 3 » : import et export en ZIP "
                      "avec le sélecteur de fichiers Android. Sauvegarde d'abord dans le jeu puis quitte-le.",
                      "Nel menu principale dell'emulatore, alla voce «Salvataggi di Tag Force 3»: importazione ed esportazione "
                      "in ZIP con il selettore di file di Android. Prima salva nel gioco e chiudilo.",
                      'En el menú principal del emulador, en «Partidas de Tag Force 3»: importar y exportar como ZIP con el '
                      'selector de archivos de Android. Antes guarda en el juego y ciérralo.'),
    'collect_three': ('Cartes manquantes ×3', 'Carte mancanti ×3', 'Cartas que faltan ×3'),
    'dp_multiplier': ('Multiplicateur de DP', 'Moltiplicatore DP', 'Multiplicador de DP'),
    'max_dp': ('DP au maximum', 'DP al massimo', 'DP al máximo'),
    'friend_multiplier': ("Multiplicateur d'Amitié", 'Moltiplicatore Amicizia', 'Multiplicador de Amistad'),
    'friend_all': ('Amitié de tous', 'Amicizia di tutti', 'Amistad de todos'),
    'booster_unlock': ('Tous les paquets en boutique', 'Tutti i pacchetti in negozio', 'Todos los paquetes en la tienda'),
    'booster_speed': ('Ouvrir les paquets aussitôt', 'Apri subito i pacchetti', 'Abrir los paquetes al instante'),
    'banlist': ('Lever la liste des Cartes Interdites/Limitées', 'Annulla la Lista di Carte Proibite/Limitate',
                'Anular la Lista de Cartas Prohibidas/Limitadas'),
    'transfer_title': ('Sauvegardes Tag Force 3', 'Salvataggi di Tag Force 3', 'Partidas de Tag Force 3'),
    'transfer_import': ('Importer une sauvegarde', 'Importa salvataggio', 'Importar partida'),
    'transfer_export': ('Exporter une sauvegarde', 'Esporta salvataggio', 'Exportar partida'),
    'transfer_backup': ('Sauvegarde tes parties en fichiers ZIP avant de désinstaller.',
                        'Esegui un backup dei salvataggi come file ZIP prima di disinstallare.',
                        'Haz una copia de tus partidas como archivos ZIP antes de desinstalar.'),
    'transfer_empty': ("Il n'y a encore aucune sauvegarde Tag Force 3.", 'Non ci sono ancora salvataggi di Tag Force 3.',
                       'Todavía no hay partidas guardadas de Tag Force 3.'),
    'transfer_choose': ('Choisis une sauvegarde', 'Scegli un salvataggio', 'Elige una partida'),
    'transfer_list_error': ('Les sauvegardes n\'ont pas pu être lues.', 'Impossibile leggere i salvataggi.',
                            'No se pudieron leer las partidas guardadas.'),
    'transfer_picker_error': ("Le sélecteur de fichiers Android n'est pas disponible.", 'Il selettore di file di Android non è disponibile.',
                              'El selector de archivos de Android no está disponible.'),
    'transfer_importing': ('Importation…', 'Importazione…', 'Importando…'),
    'transfer_exporting': ('Exportation…', 'Esportazione…', 'Exportando…'),
    'transfer_imported': ('%1$s importée', '%1$s importato', '%1$s importada'),
    'transfer_exported': ('Sauvegarde exportée en ZIP.', 'Salvataggio esportato come ZIP.', 'Partida exportada como ZIP.'),
    'transfer_conflict': ('Cette sauvegarde existe déjà. Importation arrêtée.', 'Questo salvataggio esiste già. Importazione interrotta.',
                          'Esta partida ya existe. Importación detenida.'),
    'transfer_invalid': ("L'archive est invalide ou incomplète.", "L'archivio non è valido o è incompleto.",
                         'El archivo no es válido o está incompleto.'),
    'transfer_import_error': ("Le document choisi n'a pas pu être importé.", 'Impossibile importare il documento selezionato.',
                              'No se pudo importar el documento seleccionado.'),
    'transfer_export_error': ("Le document de sauvegarde n'a pas pu être écrit.", 'Impossibile scrivere il documento di backup.',
                              'No se pudo escribir el documento de copia.'),
    'functions_ready': ('Sauvegarde chargée – fonctions prêtes.', 'Salvataggio caricato – funzioni pronte.',
                        'Partida cargada – funciones listas.'),
    'functions_waiting': ("Charge une sauvegarde de l'édition vérifiée pour utiliser ces fonctions.",
                          "Carica un salvataggio dell'edizione verificata per usare queste funzioni.",
                          'Carga una partida de la edición verificada para usar estas funciones.'),
    'edit_queued': ('Attend la fin du Duel …', 'In attesa della fine del Duello …', 'Esperando al final del Duelo …'),
    'edit_waiting': ('en attente du menu principal ou du Mode aventure', 'in attesa del menu principale o della Modalità Storia',
                     'esperando al menú principal o al Modo Historia'),
    'edit_done': ('appliqué. Sauvegarde dans le jeu pour le garder.', 'applicato. Salva nel gioco per mantenerlo.',
                  'aplicado. Guarda en el juego para conservarlo.'),
    'edit_retry': ("le jeu a modifié les données au même moment. Rien n'a été écrit, réessaie.",
                   'il gioco ha modificato i dati nello stesso momento. Non è stato scritto nulla, riprova.',
                   'el juego cambió los datos al mismo tiempo. No se escribió nada, inténtalo de nuevo.'),
    'edit_failed': ("la sauvegarde n'a pas pu être lue. Rien n'a été écrit.", 'impossibile leggere il salvataggio. Non è stato scritto nulla.',
                    'no se pudo leer la partida. No se escribió nada.'),
    'banlist_help': ('Autorise trois exemplaires de chaque carte de la liste. Désactiver rétablit la liste du jeu depuis le disque.',
                     'Consente tre copie di ogni carta della lista. Disattivandolo si ripristina la lista del gioco dal disco.',
                     'Permite tres copias de cada carta de la lista. Al desactivarlo se restaura la lista del juego desde el disco.'),
    'tempo': ('Vitesse du Duel', 'Velocità del Duello', 'Velocidad del Duelo'),
    'tempo_short': ('Vitesse %1$d×', 'Velocità %1$d×', 'Velocidad %1$d×'),
    'tempo_value': ('Vitesse du Duel : %1$d× (%2$s)', 'Velocità del Duello: %1$d× (%2$s)', 'Velocidad del Duelo: %1$d× (%2$s)'),
    'tempo_original': ('originale', 'originale', 'original'),
    'tempo_faster': ('plus rapide', 'più veloce', 'más rápida'),
    'tempo_help': ("Accélère dans le jeu les animations, les tours de l'adversaire, les changements de phase et le décompte des LP. "
                   "La musique, les règles et les décisions de l'adversaire restent identiques. Tant que tu maintiens une touche, "
                   'le Duel se déroule normalement. Désactivé quand le WLAN est actif.',
                   "Accelera nel gioco le animazioni, i turni dell'avversario, i cambi di fase e il conteggio dei LP. Musica, regole "
                   "e decisioni dell'avversario restano invariate. Finché tieni premuto un tasto il Duello procede normalmente. "
                   'Disattivato quando il WLAN è attivo.',
                   'Acelera dentro del juego las animaciones, los turnos del oponente, los cambios de fase y el recuento de LP. '
                   'La música, las reglas y las decisiones del oponente no cambian. Mientras mantienes pulsado un botón, el Duelo '
                   'avanza con normalidad. Desactivado con el WLAN activo.'),
    'speed_network': ('désactivé : WLAN actif', 'disattivato: WLAN attivo', 'desactivado: WLAN activo'),
    'speed_unavailable': ('non disponible', 'non disponibile', 'no disponible'),
    'tempo_short_60': ('Vitesse %1$d× · 60 FPS', 'Velocità %1$d× · 60 FPS', 'Velocidad %1$d× · 60 FPS'),
    'fps': ("Fréquence d'images", 'Frequenza fotogrammi', 'Fotogramas por segundo'),
    'fps_original': ('30 FPS', '30 FPS', '30 FPS'),
    'fps_60': ('60 FPS', '60 FPS', '60 FPS'),
    'fps_help': ('À 2× et 4×, 60 FPS affiche chaque image calculée par le jeu, à la même vitesse et avec la même musique. '
                 "À 1×, le jeu compte ses animations en images, il n'y a donc pas de 60 FPS.",
                 'A 2× e 4×, 60 FPS mostra ogni fotogramma calcolato dal gioco, alla stessa velocità e con la stessa musica. '
                 'A 1× il gioco conta le animazioni in fotogrammi, quindi i 60 FPS non sono disponibili.',
                 'A 2× y 4×, 60 FPS muestra cada fotograma que calcula el juego, a la misma velocidad y con la misma música. '
                 'A 1× el juego cuenta sus animaciones en fotogramas, por eso no hay 60 FPS.'),
    'friend_story_only': ("L'Amitié ne peut être modifiée qu'en Mode aventure, car chaque chapitre a sa propre limite.",
                          "L'Amicizia si può modificare solo nella Modalità Storia, perché ogni capitolo ha un proprio limite.",
                          'La Amistad solo se puede cambiar en el Modo Historia, porque cada capítulo tiene su propio límite.'),
    'friend_help': ("Multiplie les gains d'Amitié de l'histoire, au plus jusqu'à la limite du chapitre en cours (1 000 par chapitre, "
                    "jusqu'à 8 000).",
                    'Moltiplica i guadagni di Amicizia della storia, al massimo fino al limite del capitolo attuale (1.000 per '
                    'capitolo, fino a 8.000).',
                    'Multiplica la Amistad que se gana en la historia, como mucho hasta el límite del capítulo actual (1.000 por '
                    'capítulo, hasta 8.000).'),
    'booster_help': ("Met en vente les 48 paquets. Fonctionne une fois l'histoire commencée et avant d'entrer dans la boutique ; "
                     "les paquets des chapitres suivants restent épuisés jusqu'à ce que l'histoire les atteigne.",
                     "Mette in vendita tutti i 48 pacchetti. Funziona dopo l'inizio della storia e prima di entrare nel negozio; "
                     'i pacchetti dei capitoli successivi restano esauriti finché la storia non li raggiunge.',
                     'Pone a la venta los 48 paquetes. Funciona cuando ha empezado la historia y antes de entrar en la tienda; '
                     'los paquetes de capítulos posteriores siguen agotados hasta que la historia llegue a ellos.'),
    'booster_speed_help': ("Appuie une fois sur « ouvrir tous les paquets » (✕) du jeu quand l'animation d'ouverture commence.",
                           "Preme una volta il comando del gioco «apri tutti i pacchetti» (✕) quando inizia l'animazione di apertura.",
                           'Pulsa una vez el «abrir todos los paquetes» (✕) del propio juego cuando empieza la animación de apertura.'),
    'booster_leave_shop': ("quitte d'abord la boutique. Rien n'a été écrit.", 'prima esci dal negozio. Non è stato scritto nulla.',
                           'sal primero de la tienda. No se escribió nada.'),
    'booster_story_first': ("commence d'abord une fois le Mode aventure. Rien n'a été écrit.",
                            'prima avvia una volta la Modalità Storia. Non è stato scritto nulla.',
                            'inicia primero una vez el Modo Historia. No se escribió nada.'),
    'booster_done': ('tous les paquets sont en vente. Entre dans la boutique et sauvegarde dans le jeu pour le garder.',
                     'tutti i pacchetti sono in vendita. Entra nel negozio e salva nel gioco per mantenerlo.',
                     'todos los paquetes están a la venta. Entra en la tienda y guarda en el juego para conservarlo.'),
    'atk_def': ('ATK %1$s · DEF %2$s', 'ATK %1$s · DEF %2$s', 'ATK %1$s · DEF %2$s'),
    'current_values': ('Valeurs actuelles du Duel · ATK %1$d · DEF %2$d', 'Valori attuali del Duello · ATK %1$d · DEF %2$d',
                       'Valores actuales del Duelo · ATK %1$d · DEF %2$d'),
    'duo_field': ('Terrain Duo', 'Campo Duo', 'Campo Duo'),
    'duo_field_help': ("Affiche le Duel sur l'écran supérieur en vrai 16:9 : terrain au centre, duellistes dans les coins, sans "
                       "bandes noires. Infos des cartes, LP et tour sont sur cet écran. Désactivé : affichage d'origine.",
                       'Mostra il Duello sullo schermo superiore in vero 16:9: campo al centro, duellanti negli angoli, senza bande '
                       'nere. Info delle carte, LP e turno sono su questo schermo. Disattivato: visualizzazione originale.',
                       'Muestra el Duelo en la pantalla superior en 16:9 real: campo en el centro, duelistas en las esquinas, sin '
                       'franjas negras. La información de cartas, los LP y el turno están en esta pantalla. Desactivado: vista original.'),
    'tab_display': ('Affichage', 'Schermo', 'Pantalla'),
    'tab_duel': ('Duel', 'Duello', 'Duelo'),
    'tab_progress': ('Aides de jeu', 'Aiuti di gioco', 'Ayudas de juego'),
    'tab_system': ('Système', 'Sistema', 'Sistema'),
    'language': ('Langue', 'Lingua', 'Idioma'),
    'language_help': ("Langue des cartes, des Recettes de Deck et de cet écran. Auto suit la langue du jeu (menu principal → "
                      "Sélection de la langue ; une sauvegarde apporte la sienne). Les illustrations sont les mêmes dans toutes les langues.",
                      'Lingua delle carte, delle Ricette dei Deck e di questo schermo. Auto segue la lingua del gioco (Menu Principale '
                      '→ Parametri lingua; un salvataggio porta la propria). Le illustrazioni sono uguali in tutte le lingue.',
                      'Idioma de las cartas, las Recetas de Deck y esta pantalla. Auto sigue el idioma del juego (Menú Principal → '
                      'Ajustes del idioma; una partida trae el suyo). Las ilustraciones son iguales en todos los idiomas.'),
    'language_auto': ('Auto', 'Auto', 'Auto'),
    'language_status': ('Jeu : %1$s · affiché : %2$s', 'Gioco: %1$s · mostrato: %2$s', 'Juego: %1$s · mostrado: %2$s'),
    'language_unknown': ('pas encore détectée', 'non ancora rilevata', 'aún no detectado'),
    'language_fallback': ("L'archive de cartes %1$s n'a pas pu être vérifiée, l'anglais est donc affiché.",
                          "Impossibile verificare l'archivio delle carte %1$s, quindi viene mostrato l'inglese.",
                          'No se pudo verificar el archivo de cartas %1$s, por eso se muestra el inglés.'),
    'text_size': ('Taille du texte', 'Dimensione del testo', 'Tamaño del texto'),
    'text_size_help': ('Taille du texte des cartes sur cet écran. Le texte tient toujours dans sa colonne.',
                       'Dimensione del testo delle carte su questo schermo. Il testo entra sempre nella sua colonna.',
                       'Tamaño del texto de las cartas en esta pantalla. El texto siempre cabe en su columna.'),
    'text_normal': ('Normal', 'Normale', 'Normal'),
    'text_large': ('Grand', 'Grande', 'Grande'),
    'speed_1': ('1×', '1×', '1×'),
    'speed_2': ('2×', '2×', '2×'),
    'speed_4': ('4×', '4×', '4×'),
    'option_auto_draw': ('Pioche automatique', 'Estrazione Automatica', 'Robo automático'),
    'option_auto_draw_help': ("Pioche au début de ton tour sans appuyer sur une touche. Option du menu Options du jeu ; s'applique à "
                              'partir du prochain Duel et est conservée quand tu sauvegardes.',
                              'Pesca all\'inizio del tuo turno senza premere tasti. Opzione del menu Opzioni del gioco; vale dal '
                              'prossimo Duello e resta quando salvi.',
                              'Roba al inicio de tu turno sin pulsar ningún botón. Opción del menú Opciones del juego; se aplica '
                              'desde el siguiente Duelo y se conserva al guardar.'),
    'option_animation': ('Animation des cartes', 'Animazione delle Carte', 'Animación de la carta'),
    'option_animation_help': ("Vitesse de déplacement des cartes pendant le Duel. Option du jeu ; s'applique à partir du prochain "
                              'Duel et est conservée quand tu sauvegardes.',
                              'Velocità con cui si muovono le carte durante il Duello. Opzione del gioco; vale dal prossimo Duello '
                              'e resta quando salvi.',
                              'Velocidad a la que se mueven las cartas en el Duelo. Opción del juego; se aplica desde el siguiente '
                              'Duelo y se conserva al guardar.'),
    'option_effects': ('Effets pendant le Duel', 'Effetti Duello', 'Efectos del Duelo'),
    'option_effects_help': ("Animations d'effets supplémentaires pendant les Duels. Option du jeu ; s'applique à partir du prochain "
                            'Duel et est conservée quand tu sauvegardes.',
                            'Animazioni di effetti aggiuntive nei Duelli. Opzione del gioco; vale dal prossimo Duello e resta '
                            'quando salvi.',
                            'Animaciones de efectos adicionales en los Duelos. Opción del juego; se aplica desde el siguiente '
                            'Duelo y se conserva al guardar.'),
    'option_messages': ('Vitesse des messages', 'Velocità messaggi', 'Velocidad del mensaje'),
    'option_messages_help': ("Vitesse d'affichage des messages du Duel. Option du jeu ; s'applique à partir du prochain Duel et est "
                             'conservée quand tu sauvegardes.',
                             'Velocità con cui compaiono i messaggi del Duello. Opzione del gioco; vale dal prossimo Duello e '
                             'resta quando salvi.',
                             'Velocidad a la que aparecen los mensajes del Duelo. Opción del juego; se aplica desde el siguiente '
                             'Duelo y se conserva al guardar.'),
    'option_confirm': ("Confirmation d'activation", 'Conferma attivazione', 'Confirmar activación'),
    'option_confirm_help': ("Demande confirmation avant l'activation d'une carte. Option du jeu ; s'applique à partir du prochain "
                            'Duel et est conservée quand tu sauvegardes.',
                            "Chiede conferma prima dell'attivazione di una carta. Opzione del gioco; vale dal prossimo Duello e "
                            'resta quando salvi.',
                            'Pide confirmación antes de activar una carta. Opción del juego; se aplica desde el siguiente Duelo '
                            'y se conserva al guardar.'),
    'option_placement': ('Placement de la carte', 'Piazzamento Carta', 'Colocación de Carta'),
    'option_placement_help': ("Automatique : le jeu choisit la zone. Manuel : tu la choisis. Option du jeu ; s'applique à partir du "
                              'prochain Duel et est conservée quand tu sauvegardes.',
                              'Auto: il gioco sceglie la zona. Manuale: la scegli tu. Opzione del gioco; vale dal prossimo Duello '
                              'e resta quando salvi.',
                              'Auto: el juego elige la zona. Manual: la eliges tú. Opción del juego; se aplica desde el siguiente '
                              'Duelo y se conserva al guardar.'),
    'option_destiny': ('Pioche de Destinée', 'Pesca del Destino', 'Robo del Destino'),
    'option_destiny_help': ("L'option Pioche de Destinée du jeu. Option du jeu ; s'applique à partir du prochain Duel et est "
                            'conservée quand tu sauvegardes.',
                            "L'opzione Pesca del Destino del gioco. Opzione del gioco; vale dal prossimo Duello e resta quando salvi.",
                            'La opción Robo del Destino del juego. Opción del juego; se aplica desde el siguiente Duelo y se '
                            'conserva al guardar.'),
    'value_slow': ('Lent', 'Piano', 'Lenta'),
    'value_normal': ('Normal', 'Normale', 'Normal'),
    'value_fast': ('Rapide', 'Veloce', 'Rápida'),
    'value_very_fast': ('Très rapide', 'Molto veloce', 'Muy rápida'),
    'value_auto': ('Automatique', 'Auto', 'Auto'),
    'value_manual': ('Manuel', 'Manuale', 'Manual'),
    'on': ('Oui', 'On', 'Sí'),
    'off': ('Non', 'Off', 'No'),
    'not_available': ('non disponible', 'non disponibile', 'no disponible'),
    'game_options': ('Options du jeu', 'Opzioni del gioco', 'Opciones del juego'),
    'dp_multiplier_help': ('Multiplie les DP que le jeu te crédite. Les achats et tes propres modifications ne comptent pas.',
                           'Moltiplica i DP che il gioco ti accredita. Acquisti e modifiche fatte da te non vengono contati.',
                           'Multiplica los DP que te da el juego. Las compras y tus propios cambios no cuentan.'),
    'max_dp_help': ('Règle tes DP sur 999 999 999, le maximum du jeu.', 'Imposta i tuoi DP a 999.999.999, il massimo del gioco.',
                    'Pone tus DP en 999.999.999, el máximo del juego.'),
    'friend_all_help': ("Porte les 140 personnages à la limite du chapitre en cours. Mode aventure uniquement.",
                        'Porta tutti i 140 personaggi al limite del capitolo attuale. Solo nella Modalità Storia.',
                        'Sube a los 140 personajes hasta el límite del capítulo actual. Solo en el Modo Historia.'),
    'collect_help': ('Donne au moins un ou trois exemplaires de chaque carte à collectionner. Les Jetons ne sont pas inclus.',
                     'Dà almeno una o tre copie di ogni carta collezionabile. I Segna sono esclusi.',
                     'Da al menos una o tres copias de cada carta coleccionable. Las Fichas no se incluyen.'),
    'savedata_where': ('dans le menu principal', 'nel menu principale', 'en el menú principal'),
    'reset_settings': ('Réinitialiser les paramètres', 'Ripristina le impostazioni', 'Restablecer los ajustes'),
    'reset_settings_help': ('Remet tout sur cet écran aux valeurs par défaut (1×, fréquence d\'origine, Terrain Duo activé, langue '
                            'Auto, multiplicateurs ×1, recherche automatique de mises à jour désactivée). Une liste des Cartes Interdites/Limitées levée est rétablie. Les options '
                            'du jeu appartiennent à la sauvegarde et restent.',
                            'Riporta tutto su questo schermo ai valori predefiniti (1×, frequenza originale, Campo Duo attivo, '
                            'lingua Auto, moltiplicatori ×1, ricerca automatica degli aggiornamenti disattivata). Una Lista di Carte Proibite/Limitate annullata viene ripristinata. '
                            'Le opzioni del gioco appartengono al salvataggio e restano.',
                            'Devuelve todo en esta pantalla a los valores predeterminados (1×, fotogramas originales, Campo Duo '
                            'activado, idioma Auto, multiplicadores ×1, búsqueda automática de actualizaciones desactivada). Una Lista de Cartas Prohibidas/Limitadas anulada se '
                            'restaura. Las opciones del juego pertenecen a la partida y se mantienen.'),
    'reset': ('Réinitialiser', 'Ripristina', 'Restablecer'),
    'reset_done': ('valeurs par défaut rétablies', 'valori predefiniti ripristinati', 'valores predeterminados restaurados'),
    'version': ('Version', 'Versione', 'Versión'),
    'version_help': ("Version de l'appli, build et édition du jeu vérifiée.", "Versione dell'app, build ed edizione del gioco verificata.",
                     'Versión de la app, compilación y edición del juego verificada.'),
    'version_value': ('Appli %1$s\nBuild %2$s\nJeu %3$s v%4$s\nRecettes de Deck : %5$s',
                      'App %1$s\nBuild %2$s\nGioco %3$s v%4$s\nRicette dei Deck: %5$s',
                      'App %1$s\nCompilación %2$s\nJuego %3$s v%4$s\nRecetas de Deck: %5$s'),
    'run': ('Lancer', 'Esegui', 'Ejecutar'),
    'confirm_short': ('Sûr ?', 'Sicuro?', '¿Seguro?'),
    'deck_db': ('Recettes de Deck', 'Ricette dei Deck', 'Recetas de Deck'),
    'deck_db_hub': ('Découvrir, comparer et marquer des Decks', 'Scopri, confronta e segna i Deck', 'Descubre, compara y marca Decks'),
    'hub_title': ('TagForce-Duo %1$s', 'TagForce-Duo %1$s', 'TagForce-Duo %1$s'),
    'db_characters': ('Personnages', 'Personaggi', 'Personajes'),
    'db_archetypes': ('Archétypes', 'Archetipi', 'Arquetipos'),
    'db_own': ('Mes Decks', 'I miei Deck', 'Mis Decks'),
    'db_favorites': ('Favoris', 'Preferiti', 'Favoritos'),
    'db_owner_decks': ('%1$s – Decks', '%1$s – Deck', '%1$s – Decks'),
    'db_results': ('Recherche : « %1$s »', 'Ricerca: «%1$s»', 'Búsqueda: «%1$s»'),
    'db_decks_label': ('Decks', 'Deck', 'Decks'),
    'db_theme': ('Thème', 'Tema', 'Tema'),
    'db_style': ('Style', 'Stile', 'Estilo'),
    'db_main': ('Deck principal', 'Deck principale', 'Deck principal'),
    'db_extra': ('Extra Deck', 'Extra Deck', 'Deck Extra'),
    'db_side': ('Side Deck', 'Side Deck', 'Side Deck'),
    'db_monsters': ('Monstres', 'Mostri', 'Monstruos'),
    'db_spells': ('Magies', 'Magie', 'Mágicas'),
    'db_traps': ('Pièges', 'Trappole', 'Trampas'),
    'db_owned': ('Dans la collection : %1$d cartes sur %2$d', 'Nella collezione: %1$d carte su %2$d', 'En la colección: %1$d de %2$d cartas'),
    'db_collection_unknown': ('Collection : aucune sauvegarde chargée', 'Collezione: nessun salvataggio caricato',
                              'Colección: ninguna partida cargada'),
    'db_in_deck': ('Dans le Deck ×%1$d', 'Nel Deck ×%1$d', 'En el Deck ×%1$d'),
    'db_in_collection': ('possédées %1$d', 'possedute %1$d', 'en posesión %1$d'),
    'db_packs': ('Manquante · Paquets : %1$s', 'Mancante · Pacchetti: %1$s', 'Falta · Paquetes: %1$s'),
    'db_packs_none': ('Manquante · dans aucun paquet à liste fixe', 'Mancante · in nessun pacchetto con lista fissa',
                      'Falta · en ningún paquete con lista fija'),
    'db_favorite_card': ('★ La Carte de Destinée de la Recette (données du jeu)', '★ La Carta del Destino della Ricetta (dati del gioco)',
                         '★ La Carta del Destino de la Receta (datos del juego)'),
    'db_open': ('Ouvrir', 'Apri', 'Abrir'),
    'db_show_decks': ('Voir les Decks', 'Mostra i Deck', 'Ver Decks'),
    'db_search': ('Rechercher', 'Cerca', 'Buscar'),
    'db_search_hint': ('Deck, personnage ou carte …', 'Deck, personaggio o carta …', 'Deck, personaje o carta …'),
    'db_filter': ('Filtre', 'Filtro', 'Filtro'),
    'db_view': ('Grille ou liste', 'Griglia o elenco', 'Cuadrícula o lista'),
    'db_filter_all': ('Tous les Decks', 'Tutti i Deck', 'Todos los Decks'),
    'db_filter_complete': ('Complets dans la collection', 'Completi nella collezione', 'Completos en la colección'),
    'db_filter_help': ("Fusion, Synchro et Rituel découlent de l'Extra Deck et des monstres rituels ; « Complets » de la "
                       'collection de la sauvegarde chargée.',
                       "Fusione, Synchro e Rituale derivano dall'Extra Deck e dai mostri rituali; «Completi» dalla collezione "
                       'del salvataggio caricato.',
                       'Fusión, Sincronía y Ritual se deducen del Deck Extra y de los monstruos de ritual; «Completos», de la '
                       'colección de la partida cargada.'),
    'db_fusion': ('Fusion', 'Fusione', 'Fusión'),
    'db_synchro': ('Synchro', 'Synchro', 'Sincronía'),
    'db_ritual': ('Rituel', 'Rituale', 'Ritual'),
    'db_no_extra': ("Sans Extra Deck", 'Senza Extra Deck', 'Sin Deck Extra'),
    'db_by_type': ('Type', 'Tipo', 'Tipo'),
    'db_by_attribute': ('Attribut', 'Attributo', 'Atributo'),
    'db_by_strategy': ('Stratégie', 'Strategia', 'Estrategia'),
    'db_by_series': ('Série', 'Serie', 'Serie'),
    'db_basis_type': ('Groupé selon le Type de monstre d\'au moins 40 % des monstres du Deck principal ; sinon « Mixte ».',
                      'Raggruppato per il Tipo di mostro di almeno il 40 % dei mostri del Deck principale; altrimenti «Misto».',
                      'Agrupado por el Tipo de monstruo de al menos el 40 % de los monstruos del Deck principal; si no, «Mixto».'),
    'db_basis_attribute': ("Groupé selon l'Attribut d'au moins 40 % des monstres du Deck principal ; sinon « Mixte ».",
                           "Raggruppato per l'Attributo di almeno il 40 % dei mostri del Deck principale; altrimenti «Misto».",
                           'Agrupado por el Atributo de al menos el 40 % de los monstruos del Deck principal; si no, «Mixto».'),
    'db_basis_strategy': ("Groupé selon les monstres Fusion et Synchro de l'Extra Deck et les monstres rituels du Deck principal.",
                          "Raggruppato per i mostri Fusione e Synchro dell'Extra Deck e i mostri rituali del Deck principale.",
                          'Agrupado por los monstruos de Fusión y Sincronía del Deck Extra y los monstruos de ritual del Deck principal.'),
    'db_basis_series': ("Groupé selon le premier mot du nom des cartes quand au moins six monstres d'un Deck commencent par lui.",
                        'Raggruppato per la prima parola del nome delle carte quando almeno sei mostri di un Deck iniziano con essa.',
                        'Agrupado por la primera palabra del nombre de las cartas cuando al menos seis monstruos de un Deck empiezan por ella.'),
    'db_mixed': ('Mixte', 'Misto', 'Mixto'),
    'db_player': ('Joueur (Deck de départ)', 'Giocatore (Deck iniziale)', 'Jugador (Deck inicial)'),
    'db_current': ('Deck actuel de la sauvegarde', 'Deck attuale del salvataggio', 'Deck actual de la partida'),
    'db_user_recipe': ('Recette personnelle', 'Ricetta personale', 'Receta propia'),
    'db_own_none': ('La sauvegarde chargée ne contient aucune Recette personnelle.', 'Il salvataggio caricato non contiene Ricette personali.',
                    'La partida cargada no contiene Recetas propias.'),
    'db_own_reading': ('Lecture de tes Decks dans la sauvegarde …', 'Lettura dei tuoi Deck dal salvataggio …',
                       'Leyendo tus Decks de la partida …'),
    'db_no_save': ('Aucune sauvegarde chargée. Tes Decks apparaissent dès qu\'une sauvegarde est chargée dans le jeu.',
                   'Nessun salvataggio caricato. I tuoi Deck compaiono quando un salvataggio viene caricato nel gioco.',
                   'Ninguna partida cargada. Tus Decks aparecen en cuanto se carga una partida en el juego.'),
    'db_favorites_none': ("Pas encore de favoris. Marque un Deck avec l'étoile.", 'Ancora nessun preferito. Segna un Deck con la stella.',
                          'Aún no hay favoritos. Marca un Deck con la estrella.'),
    'db_favorite': ('Favori oui ou non', 'Preferito sì o no', 'Favorito sí o no'),
    'db_no_results': ('Aucun Deck correspondant', 'Nessun Deck corrispondente', 'Ningún Deck coincide'),
    'db_loading': ('Préparation des données des Decks …', 'Preparazione dei dati dei Deck …', 'Preparando los datos de los Decks …'),
    'db_unavailable': ("Les données des Decks de ce disque n'ont pas pu être lues.", 'Impossibile leggere i dati dei Deck di questo disco.',
                       'No se pudieron leer los datos de los Decks de este disco.'),
    'db_hint': ("Touche une entrée pour l'aperçu, touche-la encore pour l'ouvrir.", "Tocca una voce per l'anteprima, toccala di nuovo per aprirla.",
                'Toca una entrada para la vista previa y otra vez para abrirla.'),
    'db_position': ('%1$d / %2$d', '%1$d / %2$d', '%1$d / %2$d'),
    'db_atk_def': ('ATK %1$s · DEF %2$s', 'ATK %1$s · DEF %2$s', 'ATK %1$s · DEF %2$s'),
    'db_key_space': ('Espace', 'Spazio', 'Espacio'),
    'db_key_delete': ('⌫', '⌫', '⌫'),
    'db_key_clear': ('Effacer', 'Cancella', 'Borrar'),
    'db_key_done': ('OK', 'Fatto', 'Listo'),
    'hub_ready': ('Prêt pour le Duel', 'Pronto a duellare', 'Listo para el Duelo'),
    'hub_speed': ("Vitesse du Duel %1$d× · fréquence d'images %2$s", 'Velocità del Duello %1$d× · frequenza fotogrammi %2$s',
                  'Velocidad del Duelo %1$d× · fotogramas %2$s'),
    'version_db_ready': ('%1$d Recettes', '%1$d Ricette', '%1$d Recetas'),
    'version_db_missing': ('non disponible', 'non disponibile', 'no disponible'),
    'db_missing': ('Manquantes', 'Mancanti', 'Faltan'),
    'db_take': ('Utiliser le Deck', 'Usa il Deck', 'Usar el Deck'),
    'db_stock': ('Requises %1$d · possédées %2$d · manquantes %3$d', 'Necessarie %1$d · possedute %2$d · mancanti %3$d',
                 'Necesarias %1$d · en posesión %2$d · faltan %3$d'),
    'db_add_card': ('＋ Ajouter %1$d', '＋ Aggiungi %1$d', '＋ Añadir %1$d'),
    'take': ('Deck « %1$s »', 'Deck «%1$s»', 'Deck «%1$s»'),
    'take_title': ('Utiliser ce Deck ?', 'Usare questo Deck?', '¿Usar este Deck?'),
    'take_sections': ('Deck principal / Extra Deck / Side Deck', 'Deck principale / Extra Deck / Side Deck',
                      'Deck principal / Deck Extra / Side Deck'),
    'take_sections_value': ('%1$d / %2$d / %3$d', '%1$d / %2$d / %3$d', '%1$d / %2$d / %3$d'),
    'take_cards': ('Cartes', 'Carte', 'Cartas'),
    'take_cards_value': ('%1$d au total · %2$d possédées · %3$d manquantes', '%1$d in totale · %2$d possedute · %3$d mancanti',
                         '%1$d en total · %2$d en posesión · faltan %3$d'),
    'take_invalid': ('Cette Recette ne respecte pas les règles de Deck du jeu et ne peut pas être utilisée.',
                     'Questa Ricetta non rispetta le regole dei Deck del gioco e non può essere usata.',
                     'Esta Receta no cumple las reglas de Deck del juego y no se puede usar.'),
    'take_banned': ('%1$d cartes dépassent la liste des Cartes Interdites/Limitées de ta sauvegarde (%2$s). Active « Lever la liste '
                    'des Cartes Interdites/Limitées » dans Aides de jeu pour utiliser ce Deck.',
                    '%1$d carte superano la Lista di Carte Proibite/Limitate del tuo salvataggio (%2$s). Attiva «Annulla la Lista '
                    'di Carte Proibite/Limitate» in Aiuti di gioco per usare questo Deck.',
                    '%1$d cartas superan la Lista de Cartas Prohibidas/Limitadas de tu partida (%2$s). Activa «Anular la Lista de '
                    'Cartas Prohibidas/Limitadas» en Ayudas de juego para usar este Deck.'),
    'take_unavailable': ("Le jeu n'autorise pas ces cartes dans ta sauvegarde : %1$s.",
                         'Il gioco non consente queste carte nel tuo salvataggio: %1$s.',
                         'El juego no permite estas cartas en tu partida: %1$s.'),
    'take_backup_unknown': ('Lecture de tes emplacements de Recette …', 'Lettura dei tuoi slot delle Ricette …',
                            'Leyendo tus espacios de Receta …'),
    'take_backup_has': ("Ton Deck actuel « %1$s » est déjà sauvegardé dans l'emplacement de Recette %2$d.",
                        'Il tuo Deck attuale «%1$s» è già salvato nello slot Ricetta %2$d.',
                        'Tu Deck actual «%1$s» ya está guardado en el espacio de Receta %2$d.'),
    'take_backup_will': ("Ton Deck actuel « %1$s » est d'abord sauvegardé dans l'emplacement de Recette %2$d (dans le jeu sous "
                         '« Charger une Recette »).',
                         'Il tuo Deck attuale «%1$s» viene prima salvato nello slot Ricetta %2$d (nel gioco in «Carica Ricetta»).',
                         'Tu Deck actual «%1$s» se guarda primero en el espacio de Receta %2$d (en el juego, en «Cargar Receta»).'),
    'take_backup_full': ('Les 50 emplacements de Recette sont occupés. Ton Deck actuel « %1$s » est remplacé sans sauvegarde.',
                         'Tutti i 50 slot Ricetta sono occupati. Il tuo Deck attuale «%1$s» viene sostituito senza backup.',
                         'Los 50 espacios de Receta están ocupados. Tu Deck actual «%1$s» se sustituye sin copia.'),
    'take_keep': ("La modification s'applique tout de suite au jeu en cours. Sauvegarde ensuite dans le jeu pour la garder.",
                  'La modifica vale subito per la partita in corso. Poi salva nel gioco per mantenerla.',
                  'El cambio se aplica al instante a la partida en curso. Después guarda en el juego para conservarlo.'),
    'take_cancel': ('Annuler', 'Annulla', 'Cancelar'),
    'take_add_only': ('Ajouter les cartes seulement', 'Aggiungi solo le carte', 'Solo añadir cartas'),
    'take_add_label': ('Cartes manquantes pour « %1$s »', 'Carte mancanti per «%1$s»', 'Cartas que faltan para «%1$s»'),
    'take_confirm': ('Utiliser le Deck', 'Usa il Deck', 'Usar el Deck'),
    'take_confirm_add': ('Ajouter et utiliser', 'Aggiungi e usa', 'Añadir y usar'),
    'take_confirm_unsaved': ('Utiliser sans sauvegarde', 'Usa senza backup', 'Usar sin copia'),
    'take_confirm_add_unsaved': ('Ajouter, sans sauvegarde', 'Aggiungi, senza backup', 'Añadir, sin copia'),
    'take_no_save': ('Aucune sauvegarde chargée.', 'Nessun salvataggio caricato.', 'Ninguna partida cargada.'),
    'take_duel': ('Impossible pendant un Duel.', 'Non possibile durante un Duello.', 'No es posible durante un Duelo.'),
    'take_paused': ('Seulement quand le jeu tourne (pas dans le menu pause).', 'Solo mentre il gioco è in corso (non nel menu di pausa).',
                    'Solo mientras el juego está en marcha (no en el menú de pausa).'),
    'take_place': ("Seulement dans le menu principal ou sur le terrain du Mode aventure, pas dans la Modification du Deck, la "
                   "boutique ou d'autres parties du jeu.",
                   'Solo nel Menu Principale o sul campo della Modalità Storia, non in Modifica Deck, nel negozio o in altre parti del gioco.',
                   'Solo en el Menú Principal o en el campo del Modo Historia, no en Editar Deck, la tienda u otras partes del juego.'),
    'take_waiting': ('en cours …', 'in corso …', 'en curso …'),
    'take_cancelled': ("annulé. Rien n'a été modifié.", 'annullato. Non è stato cambiato nulla.', 'cancelado. No se cambió nada.'),
    'take_damaged': ("les données de Deck de la sauvegarde ne sont pas comme prévu. Rien n'a été écrit.",
                     'i dati dei Deck nel salvataggio non sono come previsto. Non è stato scritto nulla.',
                     'los datos de Deck de la partida no son los esperados. No se escribió nada.'),
    'take_not_allowed': ("le Deck n'est pas autorisé dans cette sauvegarde (liste des Cartes Interdites/Limitées). Rien n'a été écrit.",
                         'il Deck non è consentito in questo salvataggio (Lista di Carte Proibite/Limitate). Non è stato scritto nulla.',
                         'el Deck no está permitido en esta partida (Lista de Cartas Prohibidas/Limitadas). No se escribió nada.'),
    'take_no_slot': ("plus aucun emplacement de Recette libre. Rien n'a été écrit.", 'nessuno slot Ricetta libero. Non è stato scritto nulla.',
                     'no queda ningún espacio de Receta libre. No se escribió nada.'),
    'take_cards_only': ("les cartes manquantes ont été ajoutées, mais le Deck n'a pas été repris. Réessaie.",
                        'le carte mancanti sono state aggiunte, ma il Deck non è stato preso. Riprova.',
                        'se añadieron las cartas que faltaban, pero el Deck no se adoptó. Inténtalo de nuevo.'),
    'take_done': ('utilisé, %1$d exemplaires ajoutés. %2$s Sauvegarde dans le jeu pour le garder.',
                  'in uso, %1$d copie aggiunte. %2$s Salva nel gioco per mantenerlo.',
                  'en uso, %1$d copias añadidas. %2$s Guarda en el juego para conservarlo.'),
    'take_backup': ("Ancien Deck sauvegardé dans l'emplacement de Recette %1$d.", 'Vecchio Deck salvato nello slot Ricetta %1$d.',
                    'Deck anterior guardado en el espacio de Receta %1$d.'),
    'take_backup_existing': ("L'ancien Deck est dans l'emplacement de Recette %1$d.", 'Il vecchio Deck è nello slot Ricetta %1$d.',
                             'El Deck anterior está en el espacio de Receta %1$d.'),
    'take_no_backup': ('Ancien Deck remplacé sans sauvegarde.', 'Vecchio Deck sostituito senza backup.', 'Deck anterior sustituido sin copia.'),
    'add_done': ('%1$d exemplaires ajoutés. Sauvegarde dans le jeu pour les garder.', '%1$d copie aggiunte. Salva nel gioco per mantenerle.',
                 '%1$d copias añadidas. Guarda en el juego para conservarlas.'),
    # Updater (0.5.0): Settings → System.
    'update': ('Mises à jour',
        'Aggiornamenti',
        'Actualizaciones'),
    'update_help': ("Cherche une nouvelle version de TagForce-Duo dans les publications GitHub du projet. Ne télécharge que si tu touches, vérifie la somme de contrôle, le paquet et la signature, et n'installe qu'après la demande d'Android. Sauvegardes, Decks et paramètres restent.",
        'Cerca una nuova versione di TagForce-Duo nelle release GitHub del progetto. Scarica solo se tocchi, controlla checksum, pacchetto e firma e installa solo dopo la richiesta di Android. Salvataggi, Deck e impostazioni restano.',
        'Busca una nueva versión de TagForce-Duo en las publicaciones de GitHub del proyecto. Solo descarga si tocas, comprueba la suma de control, el paquete y la firma, e instala solo después de que Android te pregunte. Las partidas, los Decks y los ajustes se mantienen.'),
    'update_auto': ('Rechercher les mises à jour automatiquement',
        'Cerca aggiornamenti automaticamente',
        'Buscar actualizaciones automáticamente'),
    'update_auto_help': ("Au plus une fois par jour au lancement du jeu, jamais pendant un Duel. Une nouvelle version s'affiche discrètement dans le menu principal ; rien n'est téléchargé ni installé tout seul. Désactivé par défaut ; sans Internet, tout fonctionne comme d'habitude.",
        "Al massimo una volta al giorno all'avvio del gioco, mai durante un Duello. Una nuova versione appare discretamente nel menu principale; niente viene scaricato o installato da solo. Disattivato di default; senza Internet tutto funziona come sempre.",
        'Como mucho una vez al día al iniciar el juego, nunca durante un Duelo. Una nueva versión aparece discretamente en el menú principal; nada se descarga ni se instala solo. Desactivado por defecto; sin Internet todo funciona como siempre.'),
    'update_versions': ('Installée : %1$s · Disponible : %2$s',
        'Installata: %1$s · Disponibile: %2$s',
        'Instalada: %1$s · Disponible: %2$s'),
    'update_unknown': ('non vérifiée',
        'non verificata',
        'sin comprobar'),
    'update_never': ("Aucune recherche de mise à jour pour l'instant.",
        'Nessuna ricerca di aggiornamenti finora.',
        'Aún no se han buscado actualizaciones.'),
    'update_last_check': ('Dernière recherche : %1$s',
        'Ultima ricerca: %1$s',
        'Última búsqueda: %1$s'),
    'update_check': ('Rechercher',
        'Cerca',
        'Buscar'),
    'update_download': ('Télécharger',
        'Scarica',
        'Descargar'),
    'update_install': ('Installer',
        'Installa',
        'Instalar'),
    'update_allow': ('Autoriser',
        'Consenti',
        'Permitir'),
    'update_notes': ('Nouveautés',
        'Novità',
        'Novedades'),
    'update_notes_hide': ('Masquer',
        'Nascondi',
        'Ocultar'),
    'update_later': ('Plus tard',
        'Più tardi',
        'Más tarde'),
    'update_checking': ('Recherche de mises à jour sur GitHub…',
        'Ricerca di aggiornamenti su GitHub…',
        'Buscando actualizaciones en GitHub…'),
    'update_current': ('Tu as déjà la version la plus récente.',
        'Hai già la versione più recente.',
        'Ya tienes la versión más reciente.'),
    'update_available': ("La version %1$s est disponible. Télécharge-la ou consulte d'abord les nouveautés.",
        'La versione %1$s è disponibile. Scaricala o guarda prima le novità.',
        'La versión %1$s está disponible. Descárgala o mira antes las novedades.'),
    'update_downloading': ('Téléchargement… %1$d %% (%2$s sur %3$s)',
        'Download in corso… %1$d%% (%2$s di %3$s)',
        'Descargando… %1$d %% (%2$s de %3$s)'),
    'update_verifying': ('Vérification du téléchargement (somme de contrôle, paquet, signature)…',
        'Verifica del download (checksum, pacchetto, firma)…',
        'Comprobando la descarga (suma de control, paquete, firma)…'),
    'update_ready': ("La version %1$s est téléchargée et vérifiée. Sauvegarde d'abord dans le jeu, puis installe.",
        'La versione %1$s è scaricata e verificata. Salva prima nel gioco, poi installa.',
        'La versión %1$s está descargada y comprobada. Guarda primero en el juego y luego instala.'),
    'update_confirm': ("Sauvegardé dans le jeu ? TagForce-Duo se ferme pour l'installation et la progression non sauvegardée est perdue. Touche à nouveau pour installer.",
        "Hai salvato nel gioco? TagForce-Duo si chiude per l'installazione e i progressi non salvati vanno persi. Tocca di nuovo per installare.",
        '¿Has guardado en el juego? TagForce-Duo se cierra para la instalación y el progreso sin guardar se pierde. Toca de nuevo para instalar.'),
    'update_installing': ("Android te demande de confirmer l'installation. TagForce-Duo se ferme ; relance-le ensuite.",
        "Android ti chiede di confermare l'installazione. TagForce-Duo si chiude; riavvialo dopo.",
        'Android te pide confirmar la instalación. TagForce-Duo se cierra; ábrelo de nuevo después.'),
    'update_permission': ("La version %1$s est prête. Android doit autoriser une fois TagForce-Duo à installer des applis : touche « Autoriser », active l'option et reviens.",
        "La versione %1$s è pronta. Android deve consentire una volta a TagForce-Duo di installare app: tocca «Consenti», attiva l'opzione e torna qui.",
        'La versión %1$s está lista. Android debe permitir una vez que TagForce-Duo instale apps: toca «Permitir», activa la opción y vuelve.'),
    'update_cancelled': ('Téléchargement annulé ; le fichier partiel a été supprimé.',
        'Download annullato; il file parziale è stato eliminato.',
        'Descarga cancelada; el archivo parcial se ha eliminado.'),
    'update_notice': ('Mise à jour %1$s',
        'Aggiornamento %1$s',
        'Actualización %1$s'),
    'update_duel': ('Pas pendant un Duel. Recherche, téléchargement et installation sont possibles ensuite.',
        'Non durante un Duello. Ricerca, download e installazione tornano possibili dopo.',
        'No durante un Duelo. Buscar, descargar e instalar vuelve a ser posible después.'),
    'update_saving': ('Le jeu sauvegarde ou charge. Attends la fin, puis installe.',
        'Il gioco sta salvando o caricando. Attendi la fine, poi installa.',
        'El juego está guardando o cargando. Espera a que termine y luego instala.'),
    'update_error_network': ("Pas de connexion à GitHub. L'appli fonctionne hors ligne comme d'habitude ; réessaie plus tard.",
        "Nessuna connessione a GitHub. L'app funziona offline come sempre; riprova più tardi.",
        'Sin conexión con GitHub. La app funciona sin conexión como siempre; inténtalo más tarde.'),
    'update_error_timeout': ("GitHub n'a pas répondu à temps. Réessaie plus tard.",
        'GitHub non ha risposto in tempo. Riprova più tardi.',
        'GitHub no respondió a tiempo. Inténtalo más tarde.'),
    'update_error_tls': ("La connexion sécurisée à GitHub n'a pas pu être vérifiée. Vérifie la date et l'heure de l'appareil, ou le réseau.",
        'Non è stato possibile verificare la connessione sicura a GitHub. Controlla data e ora del dispositivo o la rete.',
        'No se pudo comprobar la conexión segura con GitHub. Revisa la fecha y la hora del dispositivo o la red.'),
    'update_error_rate': ('La limite de GitHub pour les recherches est atteinte. Réessaie après %1$s.',
        'È stato raggiunto il limite di GitHub per le ricerche. Riprova dopo le %1$s.',
        'Se alcanzó el límite de GitHub para las búsquedas. Inténtalo después de las %1$s.'),
    'update_error_http': ("GitHub a répondu avec l'erreur %1$d. Réessaie plus tard.",
        "GitHub ha risposto con l'errore %1$d. Riprova più tardi.",
        'GitHub respondió con el error %1$d. Inténtalo más tarde.'),
    'update_error_release': ("La dernière publication sur GitHub n'a pas pu être lue. Rien n'a été téléchargé.",
        "Non è stato possibile leggere l'ultima release su GitHub. Non è stato scaricato nulla.",
        'No se pudo leer la última publicación de GitHub. No se descargó nada.'),
    'update_error_files': ("La publication ne contient pas d'APK ou de fichier de somme de contrôle correspondant. Rien n'a été téléchargé.",
        'La release non contiene un APK o un file di checksum adatto. Non è stato scaricato nulla.',
        'La publicación no tiene un APK o un archivo de suma de control adecuado. No se descargó nada.'),
    'update_error_source': ("Refusé : l'adresse n'est pas une adresse sécurisée du projet sur GitHub.",
        "Rifiutato: l'indirizzo non è un indirizzo sicuro del progetto su GitHub.",
        'Rechazado: la dirección no es una dirección segura del proyecto en GitHub.'),
    'update_error_checksum': ('Le téléchargement ne correspond pas à sa somme SHA-256 et a été supprimé.',
        'Il download non corrisponde al suo checksum SHA-256 ed è stato eliminato.',
        'La descarga no coincide con su suma SHA-256 y se ha eliminado.'),
    'update_error_incomplete': ('Le téléchargement est incomplet et a été supprimé. Réessaie.',
        'Il download è incompleto ed è stato eliminato. Riprova.',
        'La descarga está incompleta y se ha eliminado. Inténtalo de nuevo.'),
    'update_error_space': ("Pas assez d'espace libre : %1$s sont nécessaires.",
        'Spazio libero insufficiente: servono %1$s.',
        'No hay suficiente espacio libre: se necesitan %1$s.'),
    'update_error_package': ("L'APK n'est pas cette appli (autre nom de paquet) et a été supprimé.",
        "L'APK non è questa app (altro nome del pacchetto) ed è stato eliminato.",
        'El APK no es esta app (otro nombre de paquete) y se ha eliminado.'),
    'update_error_signature': ("L'APK n'est pas signé avec la même clé que cette appli et a été supprimé.",
        "L'APK non è firmato con la stessa chiave di questa app ed è stato eliminato.",
        'El APK no está firmado con la misma clave que esta app y se ha eliminado.'),
    'update_error_version': ("La version de l'APK ne correspond pas à la publication ; il a été supprimé.",
        "La versione dell'APK non corrisponde alla release; è stato eliminato.",
        'La versión del APK no coincide con la publicación; se ha eliminado.'),
    'update_error_not_newer': ("L'APK n'est pas plus récent que l'appli installée (pas de retour à une version antérieure) ; il a été supprimé.",
        "L'APK non è più recente dell'app installata (nessun downgrade); è stato eliminato.",
        'El APK no es más reciente que la app instalada (no se vuelve a versiones anteriores); se ha eliminado.'),
    'update_error_android': ("Cette mise à jour nécessite une version d'Android plus récente.",
        'Questo aggiornamento richiede una versione di Android più recente.',
        'Esta actualización necesita una versión de Android más reciente.'),
    'update_error_abi': ('Cette mise à jour ne convient pas à cet appareil (ARM 64 bits requis).',
        'Questo aggiornamento non è adatto a questo dispositivo (serve ARM a 64 bit).',
        'Esta actualización no es apta para este dispositivo (se necesita ARM de 64 bits).'),
    'update_error_apk': ("L'APK est endommagé et a été supprimé.",
        "L'APK è danneggiato ed è stato eliminato.",
        'El APK está dañado y se ha eliminado.'),
    'update_error_aborted': ('Installation annulée. La mise à jour vérifiée reste prête.',
        "Installazione annullata. L'aggiornamento verificato resta pronto.",
        'Instalación cancelada. La actualización comprobada sigue lista.'),
    'update_error_install': ("Android n'a pas installé la mise à jour (%1$s).",
        "Android non ha installato l'aggiornamento (%1$s).",
        'Android no instaló la actualización (%1$s).'),
}

# key: {quantity: (French, Italian, Spanish)}; "many" is given for every language (equal to "other").
P = {
    'db_decks': {
        'one': ('%1$d Deck', '%1$d Deck', '%1$d Deck'),
        'many': ('%1$d Decks', '%1$d Deck', '%1$d Decks'),
        'other': ('%1$d Decks', '%1$d Deck', '%1$d Decks'),
    },
    'take_missing': {
        'one': ('%1$d exemplaire manque. Seul celui-ci est ajouté avant d\'utiliser le Deck ; toutes les autres cartes restent telles quelles.',
                'Manca %1$d copia. Viene aggiunta solo quella prima di usare il Deck; tutte le altre carte restano come sono.',
                'Falta %1$d copia. Solo se añade esa antes de usar el Deck; todas las demás cartas se quedan como están.'),
        'many': ('%1$d exemplaires de %2$d cartes manquent. Seuls ceux-ci sont ajoutés avant d\'utiliser le Deck ; toutes les autres '
                 'cartes restent telles quelles.',
                 'Mancano %1$d copie di %2$d carte. Vengono aggiunte solo quelle prima di usare il Deck; tutte le altre carte restano '
                 'come sono.',
                 'Faltan %1$d copias de %2$d cartas. Solo se añaden esas antes de usar el Deck; todas las demás cartas se quedan como están.'),
        'other': ('%1$d exemplaires de %2$d cartes manquent. Seuls ceux-ci sont ajoutés avant d\'utiliser le Deck ; toutes les autres '
                  'cartes restent telles quelles.',
                  'Mancano %1$d copie di %2$d carte. Vengono aggiunte solo quelle prima di usare il Deck; tutte le altre carte restano '
                  'come sono.',
                  'Faltan %1$d copias de %2$d cartas. Solo se añaden esas antes de usar el Deck; todas las demás cartas se quedan como están.'),
    },
}

FILES = {'en': 'values', 'de': 'values-de', 'fr': 'values-fr', 'it': 'values-it', 'es': 'values-es'}
# Longest text (characters, format arguments filled with up to 7 characters) of labels that must fit one line
# on the lower screen: the updater's buttons (up to three side by side) and its notice after the version in the
# main menu title.
LIMITS = {'update_check': 14, 'update_download': 14, 'update_install': 14, 'update_allow': 14, 'update_notes': 14,
          'update_notes_hide': 14, 'update_later': 14, 'cancel': 14, 'confirm_short': 14, 'update_notice': 24}
ENTRY = re.compile(r'<(string|plurals) name="tagforce_([^"]+)"([^>]*)>(.*?)</\1>', re.S)
ITEM = re.compile(r'<item quantity="([a-z]+)">(.*?)</item>', re.S)
FORMAT = re.compile(r'%(?:\d+\$)?[sd]')


def escape(text):
    text = text.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    return text.replace('\\', '\\\\').replace("'", "\\'").replace('"', '\\"').replace('\n', '\\n')


def typography(language, text):
    """French: no-break space before : ; ? ! and inside « », so no line starts with the sign."""
    if language != 'fr':
        return text
    for sign in (':', ';', '?', '!', '»'):
        text = text.replace(' ' + sign, '\u00a0' + sign)
    return text.replace('« ', '«\u00a0')


def entries(path):
    result = {}
    for kind, key, attributes, body in ENTRY.findall(path.read_text(encoding='utf-8')):
        if kind == 'plurals':
            result[key] = (kind, attributes, dict(ITEM.findall(body)))
        else:
            result[key] = (kind, attributes, body)
    return result


def write(res):
    english = entries(res / 'values/tagforce3.xml')
    for column, language in enumerate(LANGUAGES):
        lines = ['<?xml version="1.0" encoding="utf-8"?>', '<resources>']
        for key, (kind, attributes, body) in english.items():
            if kind == 'plurals':
                lines.append(f'    <plurals name="tagforce_{key}">')
                for quantity, texts in P[key].items():
                    lines.append(f'        <item quantity="{quantity}">{escape(typography(language, texts[column]))}</item>')
                lines.append('    </plurals>')
            else:
                lines.append(f'    <string name="tagforce_{key}"{attributes}>{escape(typography(language, T[key][column]))}</string>')
        lines.append('</resources>')
        target = res / FILES[language] / 'tagforce3.xml'
        target.parent.mkdir(exist_ok=True)
        target.write_text('\n'.join(lines) + '\n', encoding='utf-8')
        print(f'{target.relative_to(res)}: {len(english)} Einträge')


def problems(text):
    """Unescaped apostrophes or quotes break Android resources (aapt2 drops or rejects them)."""
    plain = re.sub(r'\\.', '', text)
    return [c for c in ("'", '"') if c in plain]


def check(res):
    english = entries(res / 'values/tagforce3.xml')
    found = []
    for language, folder in FILES.items():
        current = entries(res / folder / 'tagforce3.xml')
        if set(current) != set(english):
            found.append(f'{language}: fehlend {sorted(set(english) - set(current))}, überzählig {sorted(set(current) - set(english))}')
        for key, (kind, attributes, body) in current.items():
            if key not in english:
                continue
            ekind, eattributes, ebody = english[key]
            if kind != ekind or attributes != eattributes:
                found.append(f'{language}: {key} Art oder Attribute weichen ab')
                continue
            if kind == 'plurals':
                if 'other' not in body or not set(ebody) <= set(body):
                    found.append(f'{language}: {key} Mengenformen {sorted(body)}')
                pairs = [(text, ebody['other']) for text in body.values()]
            else:
                pairs = [(body, ebody)]
            for text, reference in pairs:
                if not text.strip():
                    found.append(f'{language}: {key} leer')
                if sorted(FORMAT.findall(text)) != sorted(FORMAT.findall(reference)) and not (
                        kind == 'plurals' and set(FORMAT.findall(text)) <= set(FORMAT.findall(reference))):
                    found.append(f'{language}: {key} Formatangaben {FORMAT.findall(text)} statt {FORMAT.findall(reference)}')
                if problems(text):
                    found.append(f'{language}: {key} unmaskiertes {problems(text)}')
                if key in LIMITS and len(FORMAT.sub('0.10.10', re.sub(r'\\(.)', r'\1', text))) > LIMITS[key]:
                    found.append(f'{language}: {key} zu lang für eine Zeile ({len(text)} > {LIMITS[key]} Zeichen)')
    for line in found:
        print('FEHLER', line)
    keys = len(english)
    print(f'{keys} Textschlüssel in {len(FILES)} Sprachen geprüft ({", ".join(FILES)}), {len(found)} Funde')
    return not found


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in ('write', 'check'):
        sys.exit('Aufruf: tf3_strings.py write|check ANDROID-RES-ORDNER')
    res = Path(sys.argv[2])
    if sys.argv[1] == 'write':
        missing = [key for key, (kind, _, _) in entries(res / 'values/tagforce3.xml').items()
                   if (kind == 'string' and key not in T) or (kind == 'plurals' and key not in P)]
        if missing:
            sys.exit(f'Übersetzung fehlt: {missing}')
        write(res)
    if not check(res):
        sys.exit(1)


if __name__ == '__main__':
    main()
